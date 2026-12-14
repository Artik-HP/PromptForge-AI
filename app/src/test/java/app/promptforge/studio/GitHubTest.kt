package app.promptforge.studio

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** GitHubClient against local servers only: no request reaches GitHub. */
class GitHubTest {
    private lateinit var api: MockWebServer
    private lateinit var download: MockWebServer
    private lateinit var foreign: MockWebServer
    private val sha = "a".repeat(40)
    private val ref = RepoRef("octo", "demo")

    @Before fun start() {
        api = MockWebServer().apply { start() }
        download = MockWebServer().apply { start() }
        foreign = MockWebServer().apply { start() }
    }
    @After fun stop() { api.shutdown(); download.shutdown(); foreign.shutdown() }

    private fun client(token: String? = "fixture-token", limits: RepoLimits = RepoLimits()) = GitHubClient(token, productionClient,
        api.url("/"), trusted = { it.port == api.port || it.port == download.port }, limits = limits, now = { 1_000 })

    private fun zip(files: Map<String, ByteArray>): Buffer {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            files.forEach { (path, content) ->
                zip.putNextEntry(ZipEntry("octo-demo-aaaaaaa/$path")); zip.write(content); zip.closeEntry()
            }
        }
        return Buffer().write(bytes.toByteArray())
    }

    private fun info(sizeKb: Long = 10) = RepoInfo("octo/demo", "main", false, sizeKb)

    @Test fun metadataSendsTokenOnlyToTheApiWithVersionHeader() = runBlocking {
        api.enqueue(MockResponse().setBody("""{"full_name":"octo/demo","default_branch":"trunk","private":true,"size":321}"""))
        val info = client().repository(ref)
        assertEquals(RepoInfo("octo/demo", "trunk", true, 321), info)
        val request = api.takeRequest()
        assertEquals("/repos/octo/demo", request.path)
        assertEquals("Bearer fixture-token", request.getHeader("Authorization"))
        assertEquals(GITHUB_API_VERSION, request.getHeader("X-GitHub-Api-Version"))
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
    }

    @Test fun anonymousRequestsCarryNoAuthorization() = runBlocking {
        api.enqueue(MockResponse().setBody("""{"full_name":"octo/demo","default_branch":"main"}"""))
        client(token = null).repository(ref)
        assertNull(api.takeRequest().getHeader("Authorization"))
    }

    private suspend fun failure(response: MockResponse, block: suspend GitHubClient.() -> Unit): GitHubError {
        api.enqueue(response)
        return try { client().block(); fail("expected an error"); throw AssertionError() } catch (error: GitHubError) { error }
    }

    @Test fun mapsStatusCodesToPlainErrors() = runBlocking {
        assertEquals("gh_auth", failure(MockResponse().setResponseCode(401)) { repository(ref) }.code)
        assertEquals("gh_forbidden", failure(MockResponse().setResponseCode(403)) { repository(ref) }.code)
        assertEquals("gh_not_found", failure(MockResponse().setResponseCode(404)) { repository(ref) }.code)
        assertEquals("gh_branch", failure(MockResponse().setResponseCode(404)) { head(ref, "missing") }.code)
        assertEquals("gh_server", failure(MockResponse().setResponseCode(502)) { repository(ref) }.code)
    }

    @Test fun exhaustedRateLimitReportsWhenToRetry() = runBlocking {
        val limited = failure(MockResponse().setResponseCode(403).addHeader("x-ratelimit-remaining", "0")
            .addHeader("x-ratelimit-reset", "1700000000")) { repository(ref) }
        assertEquals("gh_rate", limited.code)
        assertEquals(1_700_000_000L, limited.retryAt)
        val secondary = failure(MockResponse().setResponseCode(429).addHeader("retry-after", "30")) { repository(ref) }
        assertEquals("gh_rate", secondary.code)
        assertEquals(1_030L, secondary.retryAt)
    }

    @Test fun shaNeedsNoRequestAndBranchReadsHead() = runBlocking {
        assertEquals(sha, client().head(ref, sha.uppercase()))
        assertEquals(0, api.requestCount)
        api.enqueue(MockResponse().setBody("""{"name":"main","commit":{"sha":"${"b".repeat(40)}"}}"""))
        assertEquals("b".repeat(40), client().head(ref, "main"))
        assertEquals("/repos/octo/demo/branches/main", api.takeRequest().path)
    }

    @Test fun archiveFollowsTrustedRedirectWithoutTheToken() = runBlocking {
        api.enqueue(MockResponse().setResponseCode(302).addHeader("Location", download.url("/zip/octo-demo")))
        download.enqueue(MockResponse().setBody(zip(mapOf(
            "README.md" to "# Demo\ntoken = ghp_${"x".repeat(30)}\n".toByteArray(),
            "src/Main.kt" to "fun main() = println(1)".toByteArray(),
            ".env" to "API_KEY=real-secret-value".toByteArray(),
            "config/release.jks" to byteArrayOf(1, 2, 3),
            "art/logo.png" to byteArrayOf(-119, 80, 78, 71),
            "data/blob.txt" to byteArrayOf(65, 0, 66),
            "node_modules/x/index.js" to "x".toByteArray(),
            "big.txt" to ByteArray(3000) { 'a'.code.toByte() }
        ))))
        val snapshot = client(limits = RepoLimits(fileBytes = 2048)).snapshot(info(), "main", sha)
        assertEquals("/repos/octo/demo/zipball/$sha", api.takeRequest().path)
        val archive = download.takeRequest()
        assertNull(archive.getHeader("Authorization"))
        assertNull(archive.getHeader("X-GitHub-Api-Version"))
        val kinds = snapshot.entries.associate { it.path to it.kind }
        assertEquals(FileKind.TEXT, kinds["src/Main.kt"])
        assertEquals(FileKind.SECRET, kinds[".env"])
        assertEquals(FileKind.SECRET, kinds["config/release.jks"])
        assertEquals(FileKind.BINARY, kinds["art/logo.png"])
        assertEquals(FileKind.BINARY, kinds["data/blob.txt"])
        assertEquals(FileKind.SKIPPED, kinds["node_modules/x/index.js"])
        assertEquals(FileKind.LARGE, kinds["big.txt"])
        // Secrets, binaries and oversized files are listed but never read.
        assertEquals(setOf("README.md", "src/Main.kt"), snapshot.contents.keys)
        assertFalse(snapshot.contents.values.any { it.contains("real-secret-value") || it.contains("ghp_x") })
        assertTrue(snapshot.contents.getValue("README.md").contains("[MASKED]"))
    }

    @Test fun redirectToAForeignHostStopsWithoutLeakingTheToken() = runBlocking {
        api.enqueue(MockResponse().setResponseCode(302).addHeader("Location", foreign.url("/steal")))
        val error = try { client().snapshot(info(), "main", sha); null } catch (error: GitHubError) { error }
        assertEquals("gh_redirect", error?.code)
        assertEquals(0, foreign.requestCount)
        assertNull(foreign.takeRequest(100, TimeUnit.MILLISECONDS))
    }

    @Test fun archiveStopsAtTheByteLimit() = runBlocking {
        api.enqueue(MockResponse().setBody(zip((1..40).associate { "src/file$it.kt" to ByteArray(4000) { 'k'.code.toByte() } })))
        val snapshot = client(limits = RepoLimits(archiveBytes = 2000)).snapshot(info(), "main", sha)
        assertTrue(snapshot.truncated)
        assertTrue(snapshot.entries.size < 40)
    }

    @Test fun largeRepositoryUsesTheTreeAndReportsTruncation() = runBlocking {
        api.enqueue(MockResponse().setBody("""{"sha":"$sha","truncated":true,"tree":[
            {"path":"README.md","type":"blob","size":20},
            {"path":"src","type":"tree"},
            {"path":"src/app.py","type":"blob","size":30},
            {"path":"assets/huge.json","type":"blob","size":9000000},
            {"path":".env.local","type":"blob","size":10}]}"""))
        api.enqueue(MockResponse().setBody("# Big repo"))
        api.enqueue(MockResponse().setBody("print(1)"))
        val snapshot = client().snapshot(info(sizeKb = 900_000), "main", sha)
        assertEquals("print(1)", snapshot.contents["src/app.py"])
        assertTrue(snapshot.truncated)
        assertEquals("/repos/octo/demo/git/trees/$sha?recursive=1", api.takeRequest().path)
        val read = api.takeRequest()
        assertEquals("/repos/octo/demo/contents/README.md?ref=$sha", read.path)
        assertEquals("application/vnd.github.raw+json", read.getHeader("Accept"))
        assertEquals("# Big repo", snapshot.contents["README.md"])
        val kinds = snapshot.entries.associate { it.path to it.kind }
        assertEquals(FileKind.LARGE, kinds["assets/huge.json"])
        assertEquals(FileKind.SECRET, kinds[".env.local"])
        assertNull(kinds["src"])
    }

    @Test fun issueKeepsTitleLabelsAndMarksPullRequests() = runBlocking {
        api.enqueue(MockResponse().setBody("""{"number":7,"title":"Crash on save","body":"Steps: open, save","labels":[{"name":"bug"},"ui"],"pull_request":{"url":"x"}}"""))
        val issue = client().issue(ref, 7)
        assertEquals(IssueInfo(7, "Crash on save", "Steps: open, save", listOf("bug", "ui"), pullRequest = true), issue)
        assertEquals("/repos/octo/demo/issues/7", api.takeRequest().path)
    }

    @Test fun parsesRepositoryAddressesAndIssueNumbers() {
        assertEquals(RepoRef("octo", "demo"), parseRepoRef("octo/demo"))
        assertEquals(RepoRef("octo", "demo"), parseRepoRef("https://github.com/octo/demo.git"))
        assertEquals(RepoRef("octo", "demo", "feature/login"), parseRepoRef("github.com/octo/demo/tree/feature/login"))
        assertEquals(RepoRef("octo", "demo", sha), parseRepoRef("https://github.com/octo/demo/commit/$sha"))
        listOf("", "octo", "https://gitlab.com/octo/demo", "octo/demo/issues/3", "bad owner/x", "octo/..").forEach { bad ->
            assertThrows(IllegalArgumentException::class.java) { parseRepoRef(bad) }
        }
        assertEquals(42, parseIssueNumber("#42"))
        assertEquals(7, parseIssueNumber("https://github.com/octo/demo/issues/7"))
        assertEquals(9, parseIssueNumber("https://github.com/octo/demo/pull/9"))
        assertThrows(IllegalArgumentException::class.java) { parseIssueNumber("abc") }
    }
}
