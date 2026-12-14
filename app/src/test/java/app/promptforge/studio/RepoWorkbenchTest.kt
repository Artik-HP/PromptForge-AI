package app.promptforge.studio

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** The shared repository workflow against a local server: reuse by commit, staleness, token and erase. */
class RepoWorkbenchTest {
    private lateinit var server: MockWebServer
    private val first = "1".repeat(40)
    private val second = "2".repeat(40)

    @Before fun start() { server = MockWebServer().apply { start() } }
    @After fun stop() { server.shutdown() }

    private class Tokens : RepoWorkbench.TokenStore {
        var value: String? = null
        override fun get() = value
        override fun put(token: String) { value = token }
        override fun delete() { value = null }
    }

    private fun zip(): Buffer {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("octo-demo-1111111/README.md")); zip.write("# Demo".toByteArray()); zip.closeEntry()
            zip.putNextEntry(ZipEntry("octo-demo-1111111/go.mod")); zip.write("module demo".toByteArray()); zip.closeEntry()
        }
        return Buffer().write(bytes.toByteArray())
    }
    private fun meta() = MockResponse().setBody("""{"full_name":"octo/demo","default_branch":"main","private":false,"size":5}""")
    private fun branch(sha: String) = MockResponse().setBody("""{"name":"main","commit":{"sha":"$sha"}}""")

    private suspend fun RepoWorkbench.settle() {
        withTimeout(10_000) { while (!ui.value.ready || ui.value.loading || ui.value.checking || ui.value.loadingIssue) delay(10) }
    }

    @Test fun reusesTheMapUntilTheBranchMovesAndErasesEverything() = runBlocking {
        val dir = Files.createTempDirectory("workbench")
        val tokens = Tokens()
        val statuses = mutableListOf<String>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val work = RepoWorkbench(scope, RepoStore(dir), tokens, { statuses += it },
            client = { GitHubClient(it, productionClient, server.url("/"), trusted = { url -> url.port == server.port }) })
        work.settle()
        work.draft { it.copy(input = "octo/demo") }
        server.enqueue(meta()); server.enqueue(branch(first)); server.enqueue(MockResponse().setBody(zip()))
        work.load()
        withTimeout(10_000) { while (statuses.isEmpty()) delay(10) }
        work.settle()
        assertEquals(statuses.toString() + " " + work.ui.value.error, first, work.ui.value.map?.sha)
        assertTrue("Go" in work.ui.value.map!!.stack)
        assertEquals("repo_loaded", statuses.last())

        // Same commit: metadata and branch head only, the map comes from disk.
        server.enqueue(meta()); server.enqueue(branch(first))
        work.load()
        withTimeout(10_000) { while (statuses.size < 2) delay(10) }
        work.settle()
        assertEquals("repo_current", statuses.last())
        assertEquals(5, server.requestCount)

        // After a restart the stored draft and map come back; a new commit marks the map out of date
        // with one request and nothing is downloaded.
        val restarted = RepoWorkbench(scope, RepoStore(dir), tokens, { statuses += it },
            client = { GitHubClient(it, productionClient, server.url("/"), trusted = { url -> url.port == server.port }) })
        restarted.settle()
        assertEquals(first, restarted.ui.value.map?.sha)
        server.enqueue(branch(second))
        restarted.checkStale()
        withTimeout(10_000) { while (restarted.ui.value.map?.stale != true) delay(10) }
        assertEquals(6, server.requestCount)
        restarted.checkStale()
        delay(200)
        assertEquals(6, server.requestCount)

        work.saveToken("not a token")
        withTimeout(10_000) { while (statuses.last() != "token_invalid") delay(10) }
        assertNull(tokens.value)
        work.saveToken("github_pat_" + "a".repeat(40))
        withTimeout(10_000) { while (!work.ui.value.hasToken) delay(10) }

        work.erase()
        assertNull(tokens.value)
        assertNull(RepoStore(dir).read("octo/demo"))
        assertNull(RepoStore(dir).readDraft())
        assertNull(work.ui.value.map)
        scope.cancel()
    }
}
