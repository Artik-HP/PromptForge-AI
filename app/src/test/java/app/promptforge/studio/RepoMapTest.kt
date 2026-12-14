package app.promptforge.studio

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** Repository maps built from synthetic snapshots; nothing here touches the network. */
class RepoMapTest {
    private fun snapshot(files: Map<String, String>, extra: List<RepoEntry> = emptyList()) = RepoSnapshot(
        "octo/demo", "main", "c".repeat(40), false,
        files.keys.map { RepoEntry(it, files.getValue(it).length.toLong(), classifyPath(it)) } + extra,
        files.filterKeys { classifyPath(it) == FileKind.TEXT }
    )

    private fun RepoMap.run(kind: CommandKind) = command(kind)?.command

    @Test fun androidGradleProject() {
        val map = buildRepoMap(snapshot(mapOf(
            "settings.gradle.kts" to "include(\":app\")",
            "build.gradle.kts" to "plugins { }",
            "gradlew" to "#!/bin/sh",
            "app/build.gradle.kts" to "plugins { id(\"com.android.application\") }\nandroid { buildFeatures { compose = true } }",
            "app/src/main/AndroidManifest.xml" to "<manifest/>",
            "app/src/main/java/a/MainActivity.kt" to "class MainActivity",
            "app/src/test/java/a/MainTest.kt" to "class MainTest",
            "AGENTS.md" to "Run tests before commit.",
            "README.md" to "# Demo"
        )))
        assertTrue(map.stack.containsAll(listOf("Gradle", "Android", "Jetpack Compose", "Kotlin")))
        assertEquals("./gradlew testDebugUnitTest", map.run(CommandKind.TEST))
        assertEquals("./gradlew lintDebug", map.run(CommandKind.LINT))
        assertEquals("./gradlew assembleDebug", map.run(CommandKind.BUILD))
        assertEquals(listOf("AGENTS.md"), map.rules)
        assertTrue("app/src/main/java/a/MainActivity.kt" in map.entryPoints)
        assertTrue(map.testDirs.any { it.endsWith("src/test") })
        assertTrue(map.languages.first().startsWith("Kotlin"))
    }

    @Test fun nodeProjectUsesItsPackageManagerAndScripts() {
        val map = buildRepoMap(snapshot(mapOf(
            "package.json" to """{"name":"web","scripts":{"dev":"vite","build":"vite build","test":"vitest","lint":"eslint ."},"dependencies":{"react":"19"},"devDependencies":{"typescript":"5","vite":"6"}}""",
            "pnpm-lock.yaml" to "lockfileVersion: 9",
            "src/main.ts" to "import App from './App'",
            ".github/workflows/ci.yml" to "jobs:\n  test:\n    steps:\n      - run: pnpm install\n      - run: pnpm test\n      - run: echo ${'$'}{{ secrets.TOKEN }}\n",
            "README.md" to "# Web"
        )))
        assertTrue(map.stack.containsAll(listOf("Node.js", "React", "TypeScript", "Vite", "GitHub Actions")))
        assertEquals("pnpm run build", map.run(CommandKind.BUILD))
        assertEquals("pnpm run test", map.run(CommandKind.TEST))
        assertEquals("pnpm run lint", map.run(CommandKind.LINT))
        assertEquals(listOf("pnpm install", "pnpm test"), map.commands.filter { it.kind == CommandKind.CI }.map { it.command })
        assertEquals(listOf("pnpm-lock.yaml"), map.lockFiles)
        // Lock files are listed, never read.
        assertFalse("pnpm-lock.yaml" in map.contents)
    }

    @Test fun pythonProject() {
        val map = buildRepoMap(snapshot(mapOf(
            "pyproject.toml" to "[build-system]\nrequires = [\"hatchling\"]\n[project]\ndependencies = [\"fastapi\"]\n[tool.ruff]\n",
            "requirements.txt" to "pytest\n",
            "app/main.py" to "app = FastAPI()",
            "tests/test_main.py" to "def test_ok(): pass",
            "CLAUDE.md" to "Use type hints."
        )))
        assertTrue(map.stack.containsAll(listOf("Python", "FastAPI", "pytest")))
        assertEquals("pytest", map.run(CommandKind.TEST))
        assertEquals("ruff check .", map.run(CommandKind.LINT))
        assertEquals("python -m build", map.run(CommandKind.BUILD))
        assertEquals(listOf("CLAUDE.md"), map.rules)
        assertTrue("tests" in map.testDirs)
    }

    @Test fun monorepoKeepsCommandsWithTheirFolders() {
        val map = buildRepoMap(snapshot(mapOf(
            "package.json" to """{"private":true,"scripts":{"test":"turbo test"}}""",
            "apps/web/package.json" to """{"scripts":{"build":"next build","test":"jest"},"dependencies":{"next":"15"}}""",
            "services/api/go.mod" to "module api",
            "services/api/main.go" to "package main",
            ".cursor/rules/style.mdc" to "Prefer small functions.",
            ".github/copilot-instructions.md" to "Write tests."
        )))
        assertEquals("npm test", map.commands.first { it.kind == CommandKind.TEST }.command)
        assertTrue(map.commands.any { it.directory == "apps/web" && it.command == "npm run build" })
        assertTrue(map.commands.any { it.directory == "services/api" && it.command == "go test ./..." })
        assertTrue(map.stack.containsAll(listOf("Node.js", "Next.js", "Go")))
        assertEquals(setOf(".cursor/rules/style.mdc", ".github/copilot-instructions.md"), map.rules.toSet())
    }

    @Test fun emptyRepositoryAndRepositoryWithoutReadme() {
        val empty = buildRepoMap(snapshot(emptyMap()))
        assertTrue(empty.stack.isEmpty() && empty.commands.isEmpty() && empty.tree.isEmpty() && empty.files.isEmpty())
        assertEquals(0, empty.totalFiles)
        val bare = buildRepoMap(snapshot(mapOf("main.go" to "package main", "go.mod" to "module x")))
        assertTrue(bare.docs.isEmpty())
        assertEquals("go test ./...", bare.run(CommandKind.TEST))
    }

    @Test fun skippedSecretAndBinaryFilesAreCountedButNotRead() {
        val map = buildRepoMap(snapshot(mapOf("src/a.kt" to "val a = 1"), listOf(
            RepoEntry("node_modules/react/index.js", 10, FileKind.SKIPPED),
            RepoEntry(".env", 10, FileKind.SECRET),
            RepoEntry("logo.png", 10, FileKind.BINARY),
            RepoEntry("dump.sql", 900_000, FileKind.LARGE))))
        assertEquals(1, map.skipped); assertEquals(1, map.secrets); assertEquals(1, map.binaries); assertEquals(1, map.large)
        assertEquals(setOf("src/a.kt"), map.contents.keys)
        assertTrue(map.tree.any { it.startsWith("node_modules/") })
    }

    @Test fun classifiesSecretsAndMasksTokens() {
        listOf(".env", ".env.production", "app/local.properties", "keys/release.keystore", "certs/server.pem", "id_rsa",
            "credentials.json", "upload.jks", "server.key").forEach { assertEquals(it, FileKind.SECRET, classifyPath(it)) }
        assertEquals(FileKind.TEXT, classifyPath("src/keyboard.kt"))
        assertEquals(FileKind.LOCK, classifyPath("web/package-lock.json"))
        val masked = maskSecrets("""
            token = "ghp_${"a".repeat(36)}"
            OPENROUTER=sk-or-v1-${"b".repeat(40)}
            password: hunter2hunter2
            aws = AKIAABCDEFGHIJKLMNOP
            api_key = process.env.API_KEY
        """.trimIndent())
        assertFalse(masked.contains("ghp_a") || masked.contains("sk-or-v1-b") || masked.contains("hunter2") || masked.contains("AKIAABCD"))
        assertTrue(masked.contains("process.env.API_KEY"))
    }

    @Test fun contextFollowsReadPriorityWithinTheBudget() {
        val map = buildRepoMap(snapshot(mapOf(
            "AGENTS.md" to "rules", "README.md" to "readme", "package.json" to "{}", "src/index.ts" to "x",
            "src/util/helper.ts" to "helper", "docs/guide.md" to "a".repeat(40_000))))
        val context = defaultContext(map, budget = 100)
        assertEquals(listOf("AGENTS.md", "README.md", "package.json", "src/index.ts"), context)
        assertFalse("src/util/helper.ts" in context)
        assertTrue(map.tokensOf(context) <= 100)
    }

    @Test fun treeCollapsesLargeFolders() {
        val paths = (1..30).map { "src/f$it.kt" } + listOf("README.md", "docs/a.md")
        val tree = abbreviatedTree(paths)
        assertEquals(listOf("README.md", "docs/ (1)", "  a.md", "src/ (30)"), tree)
    }

    @Test fun storeKeepsMapsAndDraftOnDiskAndClears() {
        val dir = Files.createTempDirectory("repo-store")
        val store = RepoStore(dir)
        val map = buildRepoMap(snapshot(mapOf("README.md" to "# x")))
        store.save(map)
        store.saveDraft(RepoDraft(input = "octo/demo", description = "Fixture task"))
        assertEquals(map, store.read("Octo/Demo"))
        assertEquals("Fixture task", store.readDraft()?.description)
        store.clear()
        assertNull(store.read("octo/demo"))
        assertNull(store.readDraft())
    }
}
