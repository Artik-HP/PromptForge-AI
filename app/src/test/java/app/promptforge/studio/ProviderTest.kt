package app.promptforge.studio

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal
import java.util.concurrent.TimeUnit

class ProviderTest {
    private lateinit var server: MockWebServer
    private val profile = ProviderProfile(model = "mock:free")
    private val model = Model("mock:free", "Mock", BigDecimal.ZERO, BigDecimal.ZERO, 8000)
    private fun api(key: String? = "fixture-key") = ChatApi(profile, key, productionClient, server.url("/api/v1"))
    private fun chat(stream: Boolean = false) = ChatRequest(model, "System instructions", "Untrusted material", 512, 0.3f, stream)
    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown() }

    @Test fun parsesModelPricesAndOmitsKeyFromPublicCatalog() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"mock:free","name":"Mock","pricing":{"prompt":"0","completion":"0"},"context_length":8000},{"id":"unknown"},{"id":"paid","pricing":{"prompt":"0.01","completion":"0.01"}},{"id":"extra","pricing":{"prompt":"0","completion":"0","audio_output":"1"}},{"id":"vision","pricing":{"prompt":"0","completion":"0","image":"1"}}]}"""))
        val catalog = api().models()
        assertTrue(catalog.first().free)
        assertTrue(catalog.first { it.id == "paid" }.known)
        assertFalse(catalog.first { it.id == "unknown" }.known)
        assertFalse(catalog.first { it.id == "extra" }.free)
        // Text requests never carry images, so an image rate does not make a free model paid.
        assertTrue(catalog.first { it.id == "vision" }.free)
        assertNull(server.takeRequest().getHeader("Authorization"))
    }

    @Test fun streamingUsesOnlyContentAndParsesUsage() = runBlocking {
        val events = """
            : keepalive

            data: {"model":"resolved-model","choices":[{"delta":{"reasoning":"private","content":"<th"}}]}

            data: {"choices":[{"delta":{"content":"ink>hidden</thi"}}]}

            data: {"choices":[{"delta":{"content":"nk>При"}}]}

            data: {"choices":[{"delta":{"content":"вет"},"finish_reason":"stop"}]}

            data: {"choices":[],"usage":{"prompt_tokens":5,"completion_tokens":2,"cost":0}}

            data: [DONE]

        """.trimIndent() + "\n"
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody(events))
        val text = StringBuilder()
        val result = api().complete(chat(true), { text.append(it) })
        assertEquals("Привет", text.toString())
        assertEquals("Привет", result.text)
        assertEquals("resolved-model", result.model)
        assertEquals(5, result.inputTokens)
        assertEquals(BigDecimal.ZERO, result.cost)
        val request = server.takeRequest()
        assertEquals("Bearer fixture-key", request.getHeader("Authorization"))
        val sent = request.body.readUtf8()
        assertTrue(sent.contains("\"allow_fallbacks\":false"))
        assertTrue(sent.contains("\"prompt\":\"0\""))
        assertTrue(sent.contains("\"max_completion_tokens\":512"))
        assertFalse(sent.contains("fixture-key"))
    }

    @Test fun authenticationUsesKeyEndpointAndErrorIsRedacted() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("server message containing private inputs"))
        val error = runCatching { api().check() }.exceptionOrNull() as ProviderError
        assertEquals("auth", error.code)
        assertEquals("/api/v1/key", server.takeRequest().path)
    }

    @Test fun freeRateLimitRetriesOnceAndPaidNeverRetries() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "0"))
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"content":"OK"}}]}"""))
        assertEquals("OK", api().complete(chat(), {}).text)
        assertEquals(2, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(429))
        val error = runCatching {
            api().complete(chat().copy(model = model.copy(inputRate = BigDecimal.ONE)), {})
        }.exceptionOrNull() as ProviderError
        assertEquals("rate", error.code)
        assertEquals(3, server.requestCount)
    }

    @Test fun cancellationEndsCallAndKeepsCoroutineCanceled() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val operation = async { api().complete(chat(true), {}) }
        val request = withContext(Dispatchers.IO) { server.takeRequest(4, TimeUnit.SECONDS) }
        assertNotNull(request)
        operation.cancelAndJoin()
        assertTrue(operation.isCancelled)
    }

    @Test fun missingNetworkAndTruncatedResponsesFail() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        assertEquals("network", (runCatching { api().complete(chat(), {}) }.exceptionOrNull() as ProviderError).code)
        server.enqueue(MockResponse().setBody("""{"choices":[{"finish_reason":"length","message":{"content":"cut"}}],"usage":{"prompt_tokens":10,"completion_tokens":512}}"""))
        val truncated = runCatching { api().complete(chat(), {}) }.exceptionOrNull() as ProviderError
        assertEquals("output_limit", truncated.code)
        assertEquals(512, truncated.partial?.outputTokens)
    }

    @Test fun insecureProviderAddressRejectedAndRedirectNotFollowed() = runBlocking {
        assertTrue(runCatching { validateProfile(ProviderProfile(id = "custom", baseUrl = "http://example.org/v1")) }.isFailure)
        server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/credential-collector"))
        assertEquals("api_rejected", (runCatching { api().check() }.exceptionOrNull() as ProviderError).code)
        assertEquals(1, server.requestCount)
    }

    @Test fun mockCatalogAndHttpCompletionDriveFormattedGeneration() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"data":[{"id":"mock:free","pricing":{"prompt":"0","completion":"0"},"context_length":65536}]}"""))
        server.enqueue(MockResponse().setBody("""{"model":"mock:free","choices":[{"finish_reason":"stop","message":{"content":"Проверь входные данные"}}],"usage":{"prompt_tokens":20,"completion_tokens":8,"cost":0}}"""))
        val api = api()
        val catalog = api.models()
        val input = GenerationInput("Разбери CSV", GenerationOptions(format = Format.YAML), profile.copy(stream = false))
        val engine = GenerationEngine()
        val usage = mutableListOf<UsageRecord>()
        val output = engine.run(engine.plan(input, catalog), api, false, usage = { usage += it })
        PromptFiles.validate(output.body, Format.YAML)
        assertTrue(output.body.contains("Проверь входные данные"))
        assertEquals(20, usage.single().promptTokens)
        assertEquals(2, server.requestCount)
    }
}
