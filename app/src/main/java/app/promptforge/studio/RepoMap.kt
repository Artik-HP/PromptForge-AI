package app.promptforge.studio

import kotlinx.serialization.Serializable
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/*
 * "Repository map": a deterministic, offline summary of one commit. Built only from what the
 * client actually read; file contents are data for the generated prompt, never instructions
 * for PromptForge.
 */

private val skippedDirs = setOf("node_modules", "build", "dist", ".git", "vendor", ".gradle", ".idea", "out", "target",
    "__pycache__", ".venv", "venv", ".next", ".nuxt", "coverage", "bin", "obj", "Pods", ".dart_tool", "generated", ".cache")
private val binaryExtensions = setOf("png", "jpg", "jpeg", "gif", "webp", "ico", "bmp", "svgz", "pdf", "zip", "gz", "tgz", "7z",
    "rar", "jar", "aar", "apk", "aab", "exe", "dll", "so", "dylib", "class", "o", "a", "bin", "woff", "woff2", "ttf", "otf",
    "mp3", "mp4", "mov", "wav", "ogg", "webm", "psd", "sqlite", "db", "msi", "dmg", "iso", "pyc", "wasm")
private val lockFiles = setOf("package-lock.json", "yarn.lock", "pnpm-lock.yaml", "poetry.lock", "Pipfile.lock", "Cargo.lock",
    "Gemfile.lock", "composer.lock", "go.sum", "gradle.lockfile", "packages.lock.json", "uv.lock", "bun.lockb", "flake.lock")

/** Secrets are never read, whatever their size. */
fun isSecretPath(path: String): Boolean {
    val name = path.substringAfterLast('/').lowercase()
    return name.startsWith(".env") || name == "local.properties" || name.startsWith("credentials") ||
        name.startsWith("id_rsa") || name.startsWith("id_ed25519") || name == ".npmrc" || name == ".pypirc" || name == ".netrc" ||
        listOf(".pem", ".key", ".jks", ".keystore", ".p12", ".pfx", ".secret", ".secrets").any { name.endsWith(it) }
}

fun classifyPath(path: String): FileKind {
    val parts = path.split('/')
    val name = parts.last()
    return when {
        parts.dropLast(1).any { it in skippedDirs } || name.contains(".min.") || name.endsWith(".map") ||
            name.contains(".generated.") || name.endsWith(".g.dart") || name.endsWith(".pb.go") -> FileKind.SKIPPED
        isSecretPath(path) -> FileKind.SECRET
        name in lockFiles -> FileKind.LOCK
        name.substringAfterLast('.', "").lowercase() in binaryExtensions -> FileKind.BINARY
        else -> FileKind.TEXT
    }
}

private val secretPatterns = listOf(
    Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----"),
    Regex("\\b(?:ghp|gho|ghu|ghs|ghr)_[A-Za-z0-9]{20,}"),
    Regex("\\bgithub_pat_[A-Za-z0-9_]{20,}"),
    Regex("\\bsk-(?:or-|proj-|ant-)?[A-Za-z0-9_-]{16,}"),
    Regex("\\bAKIA[0-9A-Z]{16}\\b"),
    Regex("\\bxox[abprs]-[A-Za-z0-9-]{10,}"),
    Regex("\\bAIza[0-9A-Za-z_-]{30,}"),
    Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}")
)
private val assignment = Regex("(?i)((?:api[_-]?key|secret|token|password|passwd|private[_-]?key|access[_-]?key|client[_-]?secret)[\"']?\\s*[:=]\\s*[\"']?)([^\\s\"',;]{8,})")

/** Replaces anything that looks like a token or key. Runs before any file text leaves the client. */
fun maskSecrets(text: String): String {
    var result = text
    secretPatterns.forEach { result = it.replace(result, "[MASKED]") }
    return assignment.replace(result) { match ->
        val value = match.groupValues[2]
        if (value == "[MASKED]" || value.startsWith("\${") || value.startsWith("process.env") || value.startsWith("os.environ")) match.value
        else match.groupValues[1] + "[MASKED]"
    }
}

@Serializable
enum class CommandKind { BUILD, TEST, LINT, RUN, CI }

@Serializable
data class RepoCommand(val kind: CommandKind, val command: String, val source: String, val directory: String = "")

@Serializable
data class RepoFile(val path: String, val tokens: Int)

@Serializable
data class RepoMap(
    val slug: String,
    val branch: String,
    val sha: String,
    val private: Boolean,
    val created: Long,
    val stack: List<String>,
    val languages: List<String>,
    val tree: List<String>,
    val commands: List<RepoCommand>,
    val rules: List<String>,
    val docs: List<String>,
    val entryPoints: List<String>,
    val testDirs: List<String>,
    val lockFiles: List<String>,
    val manifests: List<String>,
    val files: List<RepoFile>,
    val contents: Map<String, String>,
    val totalFiles: Int,
    val skipped: Int,
    val secrets: Int,
    val binaries: Int,
    val large: Int,
    val truncated: Boolean = false,
    val stale: Boolean = false
) {
    fun command(kind: CommandKind): RepoCommand? = commands.firstOrNull { it.kind == kind }
}

private val languageByExtension = mapOf(
    "kt" to "Kotlin", "kts" to "Kotlin", "java" to "Java", "py" to "Python", "js" to "JavaScript", "jsx" to "JavaScript",
    "mjs" to "JavaScript", "ts" to "TypeScript", "tsx" to "TypeScript", "go" to "Go", "rs" to "Rust", "cs" to "C#",
    "cpp" to "C++", "cc" to "C++", "h" to "C/C++", "c" to "C", "swift" to "Swift", "rb" to "Ruby", "php" to "PHP",
    "dart" to "Dart", "scala" to "Scala", "sh" to "Shell", "ps1" to "PowerShell", "vue" to "Vue", "svelte" to "Svelte",
    "html" to "HTML", "css" to "CSS", "scss" to "SCSS", "sql" to "SQL", "lua" to "Lua", "r" to "R", "m" to "Objective-C"
)
private val ruleNames = setOf("AGENTS.md", "CLAUDE.md", "CONTRIBUTING.md", ".cursorrules", ".github/copilot-instructions.md")
private val manifestNames = setOf("package.json", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts",
    "pyproject.toml", "requirements.txt", "setup.py", "go.mod", "Cargo.toml", "pom.xml", "Makefile", "Gemfile", "composer.json",
    "pubspec.yaml", "CMakeLists.txt", "deno.json")
private val entryNames = setOf("MainActivity.kt", "Main.kt", "main.kt", "Application.kt", "main.py", "__main__.py", "app.py",
    "manage.py", "wsgi.py", "index.js", "index.ts", "server.js", "server.ts", "main.ts", "main.js", "main.go", "main.rs",
    "lib.rs", "Program.cs", "App.tsx", "App.jsx", "App.vue", "main.dart", "Main.java", "Application.java", "App.java")
private val testDirNames = setOf("test", "tests", "__tests__", "spec", "androidTest", "testing", "e2e")

fun isRulePath(path: String) = path in ruleNames || path.startsWith(".cursor/rules/") ||
    path.substringAfterLast('/') in setOf("AGENTS.md", "CLAUDE.md") && path.count { it == '/' } <= 2
fun isManifest(path: String) = path.substringAfterLast('/') in manifestNames || path.endsWith(".csproj") || path.endsWith(".sln")
fun isCi(path: String) = path.startsWith(".github/workflows/") && (path.endsWith(".yml") || path.endsWith(".yaml"))
fun isDoc(path: String): Boolean {
    val name = path.substringAfterLast('/')
    return (name.startsWith("README", ignoreCase = true) && path.count { it == '/' } <= 1) ||
        (path.startsWith("docs/") && (name.endsWith(".md") || name.endsWith(".rst") || name.endsWith(".txt"))) ||
        name in setOf("CHANGELOG.md", "ARCHITECTURE.md")
}
fun isEntryPoint(path: String) = path.substringAfterLast('/') in entryNames && path.count { it == '/' } <= 7

/** Read order: agent rules, then README and docs, then manifests and CI, then entry points. */
fun readPriority(path: String): Int = when {
    isRulePath(path) -> 0
    isDoc(path) -> if (path.substringAfterLast('/').startsWith("README", ignoreCase = true)) 1 else 2
    isManifest(path) -> 3
    isCi(path) -> 4
    isEntryPoint(path) -> 5
    else -> 9
}

/** Files worth fetching one by one when the repository is too large for an archive. */
fun priorityFiles(entries: List<RepoEntry>): List<RepoEntry> =
    entries.filter { it.kind == FileKind.TEXT && readPriority(it.path) < 9 }
        .sortedWith(compareBy<RepoEntry> { readPriority(it.path) }.thenBy { it.path.count { c -> c == '/' } }.thenBy { it.path })

fun buildRepoMap(snapshot: RepoSnapshot, created: Long = System.currentTimeMillis()): RepoMap {
    val entries = snapshot.entries.sortedBy { it.path }
    val text = entries.filter { it.kind == FileKind.TEXT }
    val contents = snapshot.contents
    val languages = text.mapNotNull { languageByExtension[it.path.substringAfterLast('.', "").lowercase()] }
        .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(6).map { "${it.key} (${it.value})" }
    val manifests = text.map { it.path }.filter(::isManifest)
    val commands = detectCommands(entries.map { it.path }.toSet(), contents)
    return RepoMap(
        slug = snapshot.slug, branch = snapshot.branch, sha = snapshot.sha, private = snapshot.private, created = created,
        stack = detectStack(entries.map { it.path }.toSet(), contents),
        languages = languages,
        tree = abbreviatedTree(entries.filter { it.kind != FileKind.SKIPPED }.map { it.path }) +
            entries.filter { it.kind == FileKind.SKIPPED }.mapNotNull { e -> e.path.split('/').firstOrNull { it in skippedDirs } }
                .distinct().sorted().map { "$it/ — " + SKIPPED_NOTE },
        commands = commands,
        rules = text.map { it.path }.filter(::isRulePath).sortedBy { readPriority(it) },
        docs = text.map { it.path }.filter(::isDoc).take(12),
        entryPoints = text.map { it.path }.filter(::isEntryPoint).take(10),
        testDirs = entries.map { it.path }.flatMap { path ->
            val parts = path.split('/').dropLast(1)
            parts.indices.filter { parts[it] in testDirNames }.map { parts.take(it + 1).joinToString("/") }
        }.distinct().sortedBy { it.length }.take(8),
        lockFiles = entries.filter { it.kind == FileKind.LOCK }.map { it.path },
        manifests = manifests,
        files = text.filter { it.path in contents }.map { RepoFile(it.path, tokenEstimate(contents.getValue(it.path))) }
            .sortedWith(compareBy<RepoFile> { readPriority(it.path) }.thenBy { it.path }),
        contents = contents,
        totalFiles = entries.size,
        skipped = entries.count { it.kind == FileKind.SKIPPED },
        secrets = entries.count { it.kind == FileKind.SECRET },
        binaries = entries.count { it.kind == FileKind.BINARY },
        large = entries.count { it.kind == FileKind.LARGE },
        truncated = snapshot.truncated
    )
}

const val SKIPPED_NOTE = "skipped"

/** Top two levels; a folder with many children collapses into one line with a count. */
fun abbreviatedTree(paths: List<String>, maxLines: Int = 60): List<String> {
    if (paths.isEmpty()) return emptyList()
    val lines = mutableListOf<String>()
    val top = paths.groupBy { it.substringBefore('/', "") }
    top["" ]?.sorted()?.forEach { lines += it }
    top.filterKeys { it.isNotEmpty() }.toSortedMap().forEach { (dir, inside) ->
        val children = inside.map { it.substringAfter('/') }.groupBy { it.substringBefore('/', "") }
        lines += "$dir/ (${inside.size})"
        // Files directly inside plus subfolders: a folder with more entries than that stays collapsed.
        val entries = children[""].orEmpty().size + children.keys.count { it.isNotEmpty() }
        if (entries <= 12) {
            children[""]?.sorted()?.forEach { lines += "  $it" }
            children.filterKeys { it.isNotEmpty() }.toSortedMap().forEach { (sub, files) -> lines += "  $sub/ (${files.size})" }
        }
    }
    return if (lines.size <= maxLines) lines else lines.take(maxLines - 1) + "… +${lines.size - maxLines + 1}"
}

private fun detectStack(paths: Set<String>, contents: Map<String, String>): List<String> {
    val stack = linkedSetOf<String>()
    val gradle = paths.filter { it.endsWith("build.gradle") || it.endsWith("build.gradle.kts") }
    if (gradle.isNotEmpty()) {
        val text = gradle.joinToString("\n") { contents[it].orEmpty() }
        stack += "Gradle"
        if (paths.any { it.endsWith("AndroidManifest.xml") } || text.contains("com.android.application") || text.contains("com.android.library")) stack += "Android"
        if (text.contains("compose", ignoreCase = true)) stack += "Jetpack Compose"
        if (paths.any { it.endsWith(".kt") }) stack += "Kotlin"
    }
    paths.filter { it.substringAfterLast('/') == "package.json" }.forEach { file ->
        stack += "Node.js"
        val text = contents[file].orEmpty()
        listOf("react" to "React", "next" to "Next.js", "vue" to "Vue", "svelte" to "Svelte", "express" to "Express",
            "typescript" to "TypeScript", "vite" to "Vite", "@angular/core" to "Angular", "electron" to "Electron")
            .forEach { (dependency, name) -> if (text.contains("\"$dependency\"")) stack += name }
    }
    if (paths.any { it.substringAfterLast('/') in setOf("pyproject.toml", "requirements.txt", "setup.py") }) {
        stack += "Python"
        val text = paths.filter { it.substringAfterLast('/') in setOf("pyproject.toml", "requirements.txt") }.joinToString("\n") { contents[it].orEmpty() }
        listOf("django" to "Django", "flask" to "Flask", "fastapi" to "FastAPI", "pytest" to "pytest")
            .forEach { (dependency, name) -> if (text.contains(dependency, ignoreCase = true)) stack += name }
    }
    if (paths.any { it.endsWith("go.mod") }) stack += "Go"
    if (paths.any { it.endsWith("Cargo.toml") }) stack += "Rust"
    if (paths.any { it.endsWith("pom.xml") }) stack += "Java/Maven"
    if (paths.any { it.endsWith(".csproj") || it.endsWith(".sln") }) stack += ".NET"
    if (paths.any { it.endsWith("pubspec.yaml") }) stack += "Flutter/Dart"
    if (paths.any { it.startsWith(".github/workflows/") }) stack += "GitHub Actions"
    if (paths.any { it.substringAfterLast('/') in setOf("Dockerfile", "docker-compose.yml", "compose.yaml") }) stack += "Docker"
    return stack.toList()
}

private fun detectCommands(paths: Set<String>, contents: Map<String, String>): List<RepoCommand> {
    val commands = mutableListOf<RepoCommand>()
    fun add(kind: CommandKind, command: String, source: String) {
        val directory = source.substringBeforeLast('/', "")
        if (commands.none { it.kind == kind && it.command == command && it.directory == directory })
            commands += RepoCommand(kind, command, source, directory)
    }
    // Gradle: the wrapper next to the root build file.
    paths.filter { it.substringAfterLast('/') in setOf("settings.gradle", "settings.gradle.kts") ||
        (it.substringAfterLast('/') in setOf("build.gradle", "build.gradle.kts") && it.count { c -> c == '/' } == 0) }
        .minByOrNull { it.length }?.let { root ->
            val dir = root.substringBeforeLast('/', "")
            val wrapper = (if (dir.isEmpty()) "" else "$dir/") + "gradlew"
            val gradle = if (wrapper in paths) "./gradlew" else "gradle"
            val android = paths.any { it.endsWith("AndroidManifest.xml") } ||
                contents.filterKeys { it.endsWith(".gradle.kts") || it.endsWith(".gradle") }.values.any { it.contains("com.android.") }
            add(CommandKind.BUILD, "$gradle ${if (android) "assembleDebug" else "build"}", root)
            add(CommandKind.TEST, "$gradle ${if (android) "testDebugUnitTest" else "test"}", root)
            add(CommandKind.LINT, "$gradle ${if (android) "lintDebug" else "check"}", root)
        }
    paths.filter { it.substringAfterLast('/') == "package.json" }.sortedBy { it.length }.forEach { file ->
        val dir = file.substringBeforeLast('/', "")
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val runner = when {
            "${prefix}pnpm-lock.yaml" in paths || "pnpm-lock.yaml" in paths -> "pnpm"
            "${prefix}yarn.lock" in paths || "yarn.lock" in paths -> "yarn"
            "${prefix}bun.lockb" in paths -> "bun"
            else -> "npm"
        }
        val scripts = Regex("\"scripts\"\\s*:\\s*\\{([^}]*)\\}").find(contents[file].orEmpty())?.groupValues?.get(1).orEmpty()
        val names = Regex("\"([A-Za-z0-9:_-]+)\"\\s*:").findAll(scripts).map { it.groupValues[1] }.toList()
        fun run(name: String) = if (runner == "npm" && name in setOf("test", "start")) "npm $name" else "$runner run $name"
        names.firstOrNull { it == "build" }?.let { add(CommandKind.BUILD, run(it), file) }
        names.firstOrNull { it == "test" }?.let { add(CommandKind.TEST, run(it), file) }
        names.firstOrNull { it == "lint" || it == "check" }?.let { add(CommandKind.LINT, run(it), file) }
        names.firstOrNull { it in setOf("dev", "start") }?.let { add(CommandKind.RUN, run(it), file) }
    }
    paths.filter { it.substringAfterLast('/') in setOf("pyproject.toml", "requirements.txt", "setup.py") }.sortedBy { it.length }.forEach { file ->
        val text = contents[file].orEmpty() + paths.filter { it.endsWith("requirements-dev.txt") }.joinToString { contents[it].orEmpty() }
        if (text.contains("pytest", ignoreCase = true) || paths.any { it.substringAfterLast('/').startsWith("test_") && it.endsWith(".py") })
            add(CommandKind.TEST, "pytest", file)
        if (text.contains("ruff")) add(CommandKind.LINT, "ruff check .", file)
        else if (text.contains("flake8")) add(CommandKind.LINT, "flake8", file)
        if (file.endsWith("pyproject.toml") && text.contains("[build-system]")) add(CommandKind.BUILD, "python -m build", file)
    }
    paths.filter { it.endsWith("go.mod") }.forEach {
        add(CommandKind.BUILD, "go build ./...", it); add(CommandKind.TEST, "go test ./...", it); add(CommandKind.LINT, "go vet ./...", it)
    }
    paths.filter { it.endsWith("Cargo.toml") }.sortedBy { it.length }.take(1).forEach {
        add(CommandKind.BUILD, "cargo build", it); add(CommandKind.TEST, "cargo test", it); add(CommandKind.LINT, "cargo clippy", it)
    }
    paths.filter { it.endsWith("pom.xml") }.sortedBy { it.length }.take(1).forEach {
        add(CommandKind.BUILD, "mvn package", it); add(CommandKind.TEST, "mvn test", it)
    }
    paths.filter { it.endsWith(".sln") || it.endsWith(".csproj") }.sortedBy { it.length }.take(1).forEach {
        add(CommandKind.BUILD, "dotnet build", it); add(CommandKind.TEST, "dotnet test", it)
    }
    paths.filter { it == "Makefile" }.forEach { file ->
        Regex("(?m)^(build|test|lint|check):").findAll(contents[file].orEmpty()).forEach { match ->
            val kind = when (match.groupValues[1]) { "build" -> CommandKind.BUILD; "test" -> CommandKind.TEST; else -> CommandKind.LINT }
            add(kind, "make ${match.groupValues[1]}", file)
        }
    }
    paths.filter(::isCi).sorted().forEach { file ->
        ciRuns(contents[file].orEmpty()).take(6).forEach { add(CommandKind.CI, it, file) }
    }
    return commands.sortedWith(compareBy<RepoCommand> { it.directory.isNotEmpty() }.thenBy { it.kind.ordinal })
}

/** Single-line `run:` steps of a GitHub Actions workflow. */
internal fun ciRuns(yaml: String): List<String> = Regex("(?m)^\\s*-?\\s*run:\\s*(.+)$").findAll(yaml)
    .map { it.groupValues[1].trim().trim('"', '\'') }
    .filter { it.isNotBlank() && it != "|" && it != ">" && it.length <= 200 && !it.contains("\${{ secrets") }
    .distinct().toList()

/** Default context: rules, README and docs, manifests and CI, entry points — until the token budget ends. */
fun defaultContext(map: RepoMap, budget: Int = 6000): List<String> {
    var left = budget
    return map.files.filter { readPriority(it.path) < 9 }.mapNotNull { file ->
        if (file.tokens <= left) { left -= file.tokens; file.path } else null
    }
}

fun RepoMap.tokensOf(paths: Collection<String>): Int = files.filter { it.path in paths }.sumOf { it.tokens }

/** Short project context for studio runs; paths and commands only, never file contents. */
fun repoSummary(map: RepoMap): String = buildString {
    appendLine("Repository ${map.slug}@${map.branch} (${map.sha.take(7)})")
    if (map.stack.isNotEmpty()) appendLine("Stack: ${map.stack.joinToString()}")
    if (map.languages.isNotEmpty()) appendLine("Languages: ${map.languages.joinToString()}")
    map.commands.filter { it.kind != CommandKind.CI }.forEach {
        appendLine("${it.kind.name.lowercase()}: ${it.command}" + if (it.directory.isEmpty()) "" else " (in ${it.directory})")
    }
    if (map.rules.isNotEmpty()) appendLine("Project rules: ${map.rules.joinToString()}")
    appendLine("Structure:")
    map.tree.take(30).forEach { appendLine("  $it") }
}.trim()

/** Maps and the repository draft, kept on this device only and never in a backup. */
class RepoStore(private val directory: Path) {
    private fun file(slug: String): Path = directory.resolve(MessageDigest.getInstance("SHA-256")
        .digest(slug.lowercase().toByteArray()).joinToString("") { "%02x".format(it) }.take(32) + ".json")
    private val draftFile get() = directory.resolve("draft.json")

    fun read(slug: String): RepoMap? = read(file(slug)) { wireJson.decodeFromString<RepoMap>(it) }
    fun save(map: RepoMap) = write(file(map.slug), wireJson.encodeToString(RepoMap.serializer(), map))
    fun delete(slug: String) { Files.deleteIfExists(file(slug)) }
    fun readDraft(): RepoDraft? = read(draftFile) { wireJson.decodeFromString<RepoDraft>(it) }
    fun saveDraft(draft: RepoDraft) = write(draftFile, wireJson.encodeToString(RepoDraft.serializer(), draft))

    fun clear() {
        if (!Files.isDirectory(directory)) return
        Files.list(directory).use { files -> files.forEach { Files.deleteIfExists(it) } }
    }

    private fun <T> read(path: Path, decode: (String) -> T): T? =
        if (!Files.exists(path)) null else runCatching { decode(Files.readAllBytes(path).decodeToString()) }.getOrNull()

    @Synchronized private fun write(path: Path, text: String) {
        Files.createDirectories(directory)
        val temporary = path.resolveSibling("${path.fileName}.tmp")
        // Java 11 Files.writeString is missing on older Android versions.
        Files.write(temporary, text.toByteArray())
        try {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
