package app.promptforge.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/*
 * Read-only GitHub access. Kept apart from AiProvider: it never talks to an AI model.
 * Endpoints follow the GitHub REST API docs (repos, branches, git trees, contents, issues):
 * GET /repos/{o}/{r}, /branches/{b}, /zipball/{ref} (302 to a temporary download URL),
 * /git/trees/{sha}?recursive=1 (truncated past 100,000 entries or 7 MB), /contents/{path},
 * /issues/{n}. Unauthenticated calls are limited to 60 per hour, so a small repository is read
 * as one archive instead of one request per file.
 */
const val GITHUB_API = "https://api.github.com"
const val GITHUB_API_VERSION = "2026-03-10"

/** The token lives next to provider keys, under its own fixed profile, and is never part of a backup. */
val githubKeyProfile = ProviderProfile(id = "github", name = "GitHub", baseUrl = GITHUB_API)

/** Hosts a GitHub API response may redirect to. Only api.github.com ever receives the token. */
val githubRedirectHosts = setOf("api.github.com", "codeload.github.com", "github.com", "objects.githubusercontent.com")

@Serializable
data class RepoRef(val owner: String, val name: String, val ref: String = "") {
    val slug: String get() = "$owner/$name"
}

private val ownerPattern = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
private val namePattern = Regex("[A-Za-z0-9._-]{1,100}")
private val shaPattern = Regex("[0-9a-fA-F]{40}")

/** Accepts owner/repo, a github.com link, or a link to a branch (/tree/…) or commit (/commit/…). */
fun parseRepoRef(raw: String): RepoRef {
    var text = raw.trim().removeSuffix("/")
    text = text.removePrefix("https://").removePrefix("http://").removePrefix("www.")
    if (text.startsWith("github.com/", ignoreCase = true)) text = text.substring("github.com/".length)
    // Any other host (gitlab.com/…, a full URL) is not a GitHub repository.
    require(!text.contains("://") && !text.substringBefore('/').contains('.')) { "repo_invalid" }
    val parts = text.split('/').filter { it.isNotEmpty() }
    require(parts.size >= 2) { "repo_invalid" }
    val owner = parts[0]
    val name = parts[1].removeSuffix(".git")
    require(owner.matches(ownerPattern) && name.matches(namePattern) && name != "." && name != "..") { "repo_invalid" }
    val ref = when {
        parts.size >= 4 && parts[2] == "tree" -> parts.drop(3).joinToString("/")
        parts.size >= 4 && parts[2] == "commit" -> parts[3]
        parts.size == 2 -> ""
        else -> throw IllegalArgumentException("repo_invalid")
    }
    require(ref.length <= 250 && ref.none { it.isWhitespace() || it in "~^:?*[\\" } && !ref.contains("..")) { "repo_invalid" }
    return RepoRef(owner, name, ref)
}

/** Issue or pull request number from "12", "#12" or a GitHub link. */
fun parseIssueNumber(raw: String): Int {
    val text = raw.trim().removePrefix("#").substringAfterLast("/issues/").substringAfterLast("/pull/")
        .substringBefore('#').substringBefore('?').trim('/')
    return requireNotNull(text.toIntOrNull()?.takeIf { it in 1..99_999_999 }) { "issue_invalid" }
}

/** Plain-language failure; [retryAt] is the epoch second when a rate limit resets. */
class GitHubError(val code: String, val status: Int = 0, val retryAt: Long? = null) : IOException(code)

@Serializable
data class RepoInfo(val slug: String, val defaultBranch: String, val private: Boolean, val sizeKb: Long, val description: String = "")

@Serializable
data class IssueInfo(val number: Int, val title: String, val body: String, val labels: List<String>, val pullRequest: Boolean = false)

/** What the client may read. A file over [fileBytes] is listed but its content is skipped. */
data class RepoLimits(
    val archiveKb: Long = 50_000,
    val archiveBytes: Long = 60L * 1024 * 1024,
    val fileBytes: Int = 200 * 1024,
    val contentBytes: Int = 3 * 1024 * 1024,
    val treeReads: Int = 20
)

@Serializable
enum class FileKind { TEXT, BINARY, SECRET, LOCK, LARGE, SKIPPED }

@Serializable
data class RepoEntry(val path: String, val size: Long, val kind: FileKind)

/** Raw read of one commit: every path with its kind, and the masked text of readable files. */
@Serializable
data class RepoSnapshot(
    val slug: String,
    val branch: String,
    val sha: String,
    val private: Boolean,
    val entries: List<RepoEntry>,
    val contents: Map<String, String>,
    val truncated: Boolean = false
)

class GitHubClient(
    private val token: String?,
    private val client: OkHttpClient = productionClient,
    private val api: HttpUrl = GITHUB_API.toHttpUrl(),
    private val trusted: (HttpUrl) -> Boolean = { it.isHttps && it.host in githubRedirectHosts },
    private val limits: RepoLimits = RepoLimits(),
    private val now: () -> Long = { System.currentTimeMillis() / 1000 }
) {
    /** Metadata; with a token this also proves read access to a private repository. */
    suspend fun repository(ref: RepoRef): RepoInfo = get(path("repos", ref.owner, ref.name)) { response ->
        val root = json(response)
        RepoInfo(root.str("full_name") ?: ref.slug, root.str("default_branch") ?: "main",
            root.bool("private") ?: false, root.long("size") ?: 0, root.str("description").orEmpty().take(300))
    }

    /** Head commit of a branch. A 40-character SHA is already a commit and costs no request. */
    suspend fun head(ref: RepoRef, branch: String): String {
        if (branch.matches(shaPattern)) return branch.lowercase()
        return try {
            get(path("repos", ref.owner, ref.name, "branches", branch)) { response ->
                val sha = (json(response)["commit"] as? JsonObject).str("sha")
                requireNotNull(sha?.takeIf { it.matches(shaPattern) }) { "gh_invalid" }
            }
        } catch (error: GitHubError) {
            throw if (error.code == "gh_not_found") GitHubError("gh_branch", 404) else error
        }
    }

    suspend fun snapshot(info: RepoInfo, branch: String, sha: String): RepoSnapshot =
        if (info.sizeKb <= limits.archiveKb) archive(info, branch, sha) else tree(info, branch, sha)

    suspend fun issue(ref: RepoRef, number: Int): IssueInfo = get(path("repos", ref.owner, ref.name, "issues", number.toString())) { response ->
        val root = json(response)
        IssueInfo(number, root.str("title").orEmpty().take(300), maskSecrets(root.str("body").orEmpty().take(8000)),
            (root["labels"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject).str("name") ?: (it as? JsonPrimitive)?.contentOrNull }.take(12),
            root["pull_request"] is JsonObject)
    }

    /** One archive download: three API requests in total for a whole repository. */
    private suspend fun archive(info: RepoInfo, branch: String, sha: String): RepoSnapshot =
        get(path("repos", *info.slug.split('/').toTypedArray(), "zipball", sha)) { response ->
            val entries = mutableListOf<RepoEntry>()
            val contents = linkedMapOf<String, String>()
            var budget = limits.contentBytes
            val counted = CountingStream(response.body.byteStream(), limits.archiveBytes)
            ZipInputStream(counted).use { zip ->
                while (true) {
                    // At the byte limit the stream ends mid-entry; keep everything read before it.
                    val entry = try { zip.nextEntry } catch (error: IOException) { if (counted.cut) null else throw error } ?: break
                    if (entry.isDirectory) continue
                    // GitHub wraps the tree in one "owner-repo-sha/" folder.
                    val name = entry.name.substringAfter('/', "")
                    if (name.isEmpty() || name.split('/').any { it == ".." }) continue
                    val kind = classifyPath(name)
                    if (kind != FileKind.TEXT) {
                        entries += RepoEntry(name, entry.size.coerceAtLeast(0), kind)
                        continue
                    }
                    val bytes = try { zip.readAtMost(limits.fileBytes + 1) } catch (error: IOException) { if (counted.cut) break else throw error }
                    if (counted.cut) break
                    val size = if (entry.size >= 0) entry.size else bytes.size.toLong()
                    val text = decodeText(bytes)
                    val final = when {
                        bytes.size > limits.fileBytes -> FileKind.LARGE
                        text == null -> FileKind.BINARY
                        else -> FileKind.TEXT
                    }
                    entries += RepoEntry(name, size, final)
                    if (final == FileKind.TEXT && text != null && bytes.size <= budget) {
                        contents[name] = maskSecrets(text)
                        budget -= bytes.size
                    }
                }
            }
            RepoSnapshot(info.slug, branch, sha, info.private, entries, contents, truncated = counted.cut)
        }

    /** Large repository: the tree in one request, then a few priority files. */
    private suspend fun tree(info: RepoInfo, branch: String, sha: String): RepoSnapshot {
        val (owner, name) = info.slug.split('/')
        val (entries, truncated) = get(path("repos", owner, name, "git", "trees", sha).newBuilder()
            .addQueryParameter("recursive", "1").build()) { response ->
            val root = json(response)
            val items = (root["tree"] as? JsonArray).orEmpty().mapNotNull { item ->
                val node = item as? JsonObject ?: return@mapNotNull null
                if (node.str("type") != "blob") return@mapNotNull null
                val file = node.str("path") ?: return@mapNotNull null
                val size = node.long("size") ?: 0
                val kind = classifyPath(file).let { if (it == FileKind.TEXT && size > limits.fileBytes) FileKind.LARGE else it }
                RepoEntry(file, size, kind)
            }
            items to (root.bool("truncated") == true)
        }
        val contents = linkedMapOf<String, String>()
        var budget = limits.contentBytes
        for (entry in priorityFiles(entries).take(limits.treeReads)) {
            val bytes = get(path("repos", owner, name, "contents", *entry.path.split('/').toTypedArray()).newBuilder()
                .addQueryParameter("ref", sha).build(), accept = "application/vnd.github.raw+json") { response ->
                response.body.byteStream().use { it.readAtMost(limits.fileBytes + 1) }
            }
            val text = decodeText(bytes)
            if (bytes.size <= limits.fileBytes && text != null && bytes.size <= budget) {
                contents[entry.path] = maskSecrets(text)
                budget -= bytes.size
            }
        }
        return RepoSnapshot(info.slug, branch, sha, info.private, entries, contents, truncated)
    }

    private fun path(vararg segments: String): HttpUrl =
        api.newBuilder().apply { segments.forEach { addPathSegment(it) } }.build()

    private suspend fun <T> get(url: HttpUrl, accept: String = "application/vnd.github+json", read: (Response) -> T): T {
        var target = url
        repeat(4) {
            val result = execute(request(target, accept)) { response ->
                if (response.code in setOf(301, 302, 303, 307, 308)) {
                    val next = response.header("Location")?.let { target.resolve(it) } ?: throw GitHubError("gh_invalid", response.code)
                    // Never leave GitHub, and never carry the token past the API host.
                    if (!trusted(next)) throw GitHubError("gh_redirect", response.code)
                    Redirect(next)
                } else {
                    if (!response.isSuccessful) throw failure(response)
                    Done(read(response))
                }
            }
            when (result) {
                is Done -> return result.value
                is Redirect -> target = result.url
            }
        }
        throw GitHubError("gh_redirect")
    }

    private sealed interface Step<out T>
    private class Done<T>(val value: T) : Step<T>
    private class Redirect(val url: HttpUrl) : Step<Nothing>

    private fun request(url: HttpUrl, accept: String): Request = Request.Builder().url(url)
        .header("Accept", accept)
        .header("User-Agent", "PromptForge-AI")
        .apply {
            if (sameOrigin(url, api)) {
                header("X-GitHub-Api-Version", GITHUB_API_VERSION)
                if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
            }
        }.build()

    private fun sameOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port

    private fun failure(response: Response): GitHubError {
        val remaining = response.header("x-ratelimit-remaining")
        val reset = response.header("x-ratelimit-reset")?.toLongOrNull()
        val retryAfter = response.header("retry-after")?.toLongOrNull()
        return when {
            response.code in setOf(403, 429) && remaining == "0" -> GitHubError("gh_rate", response.code, reset ?: (now() + 3600))
            response.code in setOf(403, 429) && retryAfter != null -> GitHubError("gh_rate", response.code, now() + retryAfter)
            response.code == 429 -> GitHubError("gh_rate", 429, now() + 60)
            response.code == 401 -> GitHubError("gh_auth", 401)
            response.code == 403 -> GitHubError("gh_forbidden", 403)
            response.code == 404 -> GitHubError("gh_not_found", 404)
            response.code in 500..599 -> GitHubError("gh_server", response.code)
            else -> GitHubError("gh_rejected", response.code)
        }
    }

    private fun json(response: Response): JsonObject {
        val source = response.body.source()
        if (source.request(8_000_001)) throw GitHubError("gh_too_large")
        return runCatching { Json.parseToJsonElement(source.readUtf8()) as JsonObject }.getOrElse { throw GitHubError("gh_invalid") }
    }

    private suspend fun <T> execute(request: Request, transform: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(GitHubError("gh_network"))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!continuation.isActive) throw CancellationException()
                            transform(response)
                        }
                    }
                    if (continuation.isActive) result.fold(continuation::resume) { error ->
                        continuation.resumeWithException(when (error) {
                            is GitHubError -> error
                            is IOException -> GitHubError("gh_network")
                            is IllegalArgumentException -> GitHubError(error.message?.takeIf { it.startsWith("gh_") } ?: "gh_invalid")
                            else -> GitHubError("gh_invalid")
                        })
                    }
                }
            })
        }
}

/** Stops reading an archive at the byte limit; what was read so far stays usable. */
private class CountingStream(input: InputStream, private val limit: Long) : FilterInputStream(input) {
    private var count = 0L
    var cut = false
        private set

    override fun read(): Int {
        if (count >= limit) return end()
        return super.read().also { if (it >= 0) count++ }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (count >= limit) return end()
        val read = super.read(buffer, offset, minOf(length.toLong(), limit - count).toInt())
        if (read > 0) count += read
        return read
    }

    private fun end(): Int { cut = true; return -1 }
}

private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val read = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (read < 0) break
        out.write(buffer, 0, read)
    }
    return out.toByteArray()
}

/** UTF-8 text without NUL bytes, or null for binary content. */
internal fun decodeText(bytes: ByteArray): String? {
    if (bytes.take(8192).any { it == 0.toByte() }) return null
    val decoder = Charsets.UTF_8.newDecoder()
    return runCatching { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrNull()
        ?: bytes.decodeToString().takeIf { text -> text.count { it == '�' } < 8 }
}

private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject?.bool(key: String): Boolean? = (this?.get(key) as? JsonPrimitive)?.booleanOrNull
private fun JsonObject?.long(key: String): Long? = (this?.get(key) as? JsonPrimitive)?.longOrNull
