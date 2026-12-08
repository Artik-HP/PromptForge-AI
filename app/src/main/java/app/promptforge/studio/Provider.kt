package app.promptforge.studio

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.math.BigDecimal
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Model(
    val id: String,
    val name: String,
    val inputRate: BigDecimal?,
    val outputRate: BigDecimal?,
    val context: Int?,
    val maxOutput: Int? = null,
    val requestRate: BigDecimal? = BigDecimal.ZERO,
    val hasExtraRates: Boolean = false,
    val supportsTemperature: Boolean = true
) {
    val known: Boolean get() = inputRate != null && outputRate != null && requestRate != null && !hasExtraRates
    val free: Boolean get() = known && listOf(inputRate, outputRate, requestRate).all { it?.signum() == 0 }
    fun reserve(input: Int, output: Int): BigDecimal {
        require(known) { "pricing_unknown" }
        return inputRate!!.multiply(input.toBigDecimal()) + outputRate!!.multiply(output.toBigDecimal()) + requestRate!!
    }
}

data class ChatRequest(
    val model: Model, val system: String, val user: String, val output: Int, val temperature: Float,
    val stream: Boolean
)
data class Completion(
    val text: String, val model: String, val inputTokens: Int?, val outputTokens: Int?, val cost: BigDecimal?
)
class ProviderError(
    val code: String, val status: Int = 0, val retrySeconds: Long? = null, val partial: Completion? = null
) : IOException(code)

interface AiProvider {
    suspend fun check()
    suspend fun models(): List<Model>
    suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion
}

fun validateProfile(profile: ProviderProfile): HttpUrl {
    val url = requireNotNull(profile.baseUrl.toHttpUrlOrNull()) { "https_required" }
    require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() &&
        url.query == null && url.fragment == null) { "https_required" }
    require(profile.id.matches(Regex("[a-zA-Z0-9_-]{1,70}")) && profile.name.length in 1..80) { "provider_invalid" }
    require(!profile.openRouter || profile.baseUrl == OPENROUTER_URL) { "provider_invalid" }
    listOf(profile.customInputPerMillion, profile.customOutputPerMillion).filter { it.isNotBlank() }.forEach {
        require(it.toBigDecimalOrNull()?.let { rate -> rate >= BigDecimal.ZERO && rate <= BigDecimal("1000000") && rate.scale() in -6..12 } == true) { "pricing_unknown" }
    }
    return url
}

val productionClient: OkHttpClient by lazy {
    OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS).build()
}

class ChatApi(
    private val profile: ProviderProfile,
    private val key: String?,
    private val client: OkHttpClient = productionClient,
    private val base: HttpUrl = validateProfile(profile)
) : AiProvider {
    private fun request(path: String, authenticate: Boolean = true): Request.Builder {
        val url = (base.toString().trimEnd('/') + "/" + path)
        return Request.Builder().url(url).apply {
            if (authenticate && key != null) header("Authorization", "Bearer $key")
        }
    }

    override suspend fun check() {
        if (profile.openRouter) {
            require(!key.isNullOrBlank()) { "key_missing" }
            read(request("key").build(), retry = true) { json(it) }
        } else {
            models()
        }
    }

    override suspend fun models(): List<Model> {
        val path = if (profile.openRouter) "models?input_modalities=text&output_modalities=text" else "models"
        return read(request(path, authenticate = !profile.openRouter).build(), retry = true) { response ->
            val data = json(response)["data"] as? JsonArray ?: throw ProviderError("api_invalid")
            data.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val id = item.str("id")?.takeIf { it.isNotBlank() && it.length <= 200 } ?: return@mapNotNull null
                val pricing = item["pricing"] as? JsonObject
                val parameters = item["supported_parameters"] as? JsonArray
                val inputRate = pricing.money("prompt") ?: manualRate(profile.customInputPerMillion)
                val outputRate = pricing.money("completion") ?: manualRate(profile.customOutputPerMillion)
                val extra = pricing?.keys?.any { key -> extraCharge(key, pricing.money(key), id, inputRate, outputRate) } ?: false
                Model(id, item.str("name") ?: id, inputRate, outputRate,
                    item.int("context_length"), (item["top_provider"] as? JsonObject).int("max_completion_tokens"),
                    pricing.money("request") ?: BigDecimal.ZERO, extra,
                    parameters == null || parameters.any { (it as? JsonPrimitive)?.contentOrNull == "temperature" })
            }.distinctBy { it.id }.sortedWith(compareByDescending<Model> { it.free }.thenBy { it.name.lowercase() })
        }
    }

    private fun manualRate(value: String) =
        if (profile.openRouter) null else value.toBigDecimalOrNull()?.movePointLeft(6)

    override suspend fun complete(request: ChatRequest, onText: (String) -> Unit): Completion {
        require(!profile.openRouter || !key.isNullOrBlank()) { "key_missing" }
        val payload = buildJsonObject {
            put("model", request.model.id)
            put("stream", request.stream)
            put(if (profile.openRouter) "max_completion_tokens" else "max_tokens", request.output)
            if (request.model.supportsTemperature) put("temperature", request.temperature)
            putJsonArray("messages") {
                addJsonObject { put("role", "system"); put("content", request.system) }
                addJsonObject { put("role", "user"); put("content", request.user) }
            }
            if (profile.openRouter) {
                putJsonObject("usage") { put("include", true) }
                putJsonObject("provider") {
                    put("allow_fallbacks", false)
                    put("require_parameters", true)
                    putJsonObject("max_price") {
                        put("prompt", request.model.inputRate!!.movePointRight(6).toPlainString())
                        put("completion", request.model.outputRate!!.movePointRight(6).toPlainString())
                        put("request", request.model.requestRate!!.toPlainString())
                    }
                }
            }
        }.toString().toRequestBody("application/json".toMediaType())
        return read(request("chat/completions").post(payload).build(), retry = profile.openRouter && request.model.free) { response ->
            val state = CompletionReader(request.model.id, onText)
            try {
            val type = response.header("Content-Type").orEmpty()
            if (request.stream && type.startsWith("text/event-stream", ignoreCase = true)) {
                val source = response.body.source()
                val event = StringBuilder()
                var transferred = 0
                fun dispatch() {
                    if (event.isEmpty()) return
                    val message = event.toString().trim()
                    event.clear()
                    if (message == "[DONE]") state.done = true
                    else state.accept(parseObject(message), streamed = true)
                }
                while (!state.done && !source.exhausted()) {
                    val line = source.readUtf8LineStrict(512_000)
                    transferred += line.length
                    if (transferred > 2_000_000) throw ProviderError("response_limit")
                    when {
                        line.isEmpty() -> dispatch()
                        line.startsWith("data:") -> {
                            if (event.isNotEmpty()) event.append('\n')
                            event.append(line.removePrefix("data:").trimStart())
                        }
                    }
                }
                dispatch()
                state.finish(requireEnd = true)
            } else {
                state.accept(json(response), streamed = false)
                state.finish(requireEnd = false)
            }
            } catch (error: Exception) {
                throw state.interrupted(error)
            }
        }
    }

    private fun json(response: Response): JsonObject {
        val source = response.body.source()
        if (source.request(4_000_001)) throw ProviderError("response_limit")
        return parseObject(source.readUtf8())
    }

    private suspend fun <T> read(request: Request, retry: Boolean, transform: (Response) -> T): T {
        try {
            return execute(request, transform)
        } catch (error: ProviderError) {
            if (!retry || (error.status != 429 && !(request.method == "GET" && error.status in 502..504)) ||
                (error.retrySeconds ?: 0L) > 4) throw error
            delay((error.retrySeconds ?: 1).coerceAtLeast(1) * 1000)
        }
        return execute(request, transform)
    }

    private suspend fun <T> execute(request: Request, transform: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(ProviderError("network"))
                }
                override fun onResponse(call: Call, response: Response) {
                    val result = runCatching {
                        response.use {
                            if (!continuation.isActive) throw CancellationException()
                            if (!response.isSuccessful) throw httpError(response.code, response.header("Retry-After"))
                            transform(response)
                        }
                    }
                    if (continuation.isActive) {
                        result.fold(continuation::resume) { error ->
                            continuation.resumeWithException(when (error) {
                                is ProviderError -> error
                                is IOException -> ProviderError("network")
                                else -> ProviderError("api_invalid")
                            })
                        }
                    }
                }
            })
        }
}

/**
 * True when a catalog rate could make a text request cost more than the reservation covers.
 * Rates for features the app never sends (images, audio, web search) do not apply,
 * except for ":online" models, which search on every request.
 */
internal fun extraCharge(key: String, rate: BigDecimal?, model: String, input: BigDecimal?, output: BigDecimal?): Boolean =
    when (key) {
        "prompt", "completion", "request" -> rate == null
        "input_cache_read", "input_cache_write" -> rate?.let { it > (input ?: BigDecimal.ZERO) } ?: true
        // Reasoning tokens are billed as output and count against max_completion_tokens.
        "internal_reasoning" -> rate?.let { it > (output ?: BigDecimal.ZERO) } ?: true
        "web_search" -> model.endsWith(":online") && rate?.signum() != 0
        "image", "audio", "input_audio", "input_image" -> false
        else -> rate?.signum() != 0
    }

fun httpError(status: Int, retryAfter: String? = null) = ProviderError(
    when (status) {
        401, 403 -> "auth"
        402 -> "credit"
        404 -> "endpoint"
        408, 504 -> "network"
        413 -> "context_limit"
        429 -> "rate"
        in 500..599 -> "server"
        else -> "api_rejected"
    }, status, retryAfter?.toLongOrNull()
)

private class CompletionReader(private var model: String, private val onText: (String) -> Unit) {
    private val body = StringBuilder()
    private val content = VisibleContent()
    private var input: Int? = null
    private var output: Int? = null
    private var cost: BigDecimal? = null
    private var finish: String? = null
    var done = false

    fun accept(root: JsonObject, streamed: Boolean) {
        root.str("model")?.let { model = it }
        val usage = root["usage"] as? JsonObject
        input = usage.int("prompt_tokens") ?: input
        output = usage.int("completion_tokens") ?: output
        cost = usage.money("cost") ?: cost
        if (root["error"] is JsonObject) throw httpError((root["error"] as JsonObject).int("code") ?: 500)
        val choice = (root["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return
        choice.str("finish_reason")?.let { finish = it }
        val delta = (choice[if (streamed) "delta" else "message"] as? JsonObject).str("content") ?: return
        emit(content.take(delta))
    }

    private fun emit(visible: String) {
        if (visible.isEmpty()) return
        if (body.length + visible.length > MAX_TEXT) throw ProviderError("response_limit")
        body.append(visible)
        onText(visible)
    }

    private fun usageSoFar(): Completion? = Completion(body.toString(), model, input, output, cost)
        .takeIf { input != null || output != null || cost != null }

    /** Keeps the reported usage when a response breaks off or turns out to be an error. */
    fun interrupted(error: Exception): ProviderError {
        val known = error as? ProviderError
        if (known?.partial != null) return known
        val code = known?.code ?: if (error is IOException) "network" else "api_invalid"
        return ProviderError(code, known?.status ?: 0, known?.retrySeconds, usageSoFar())
    }

    fun finish(requireEnd: Boolean): Completion {
        emit(content.flush())
        val completion = Completion(body.toString(), model, input, output, cost)
        val partial = usageSoFar()
        if (finish == "length") throw ProviderError("output_limit", partial = partial)
        if (finish in setOf("error", "content_filter", "tool_calls", "function_call"))
            throw ProviderError("api_rejected", partial = partial)
        if (requireEnd && !done && finish == null) throw ProviderError("network", partial = partial)
        if (body.isBlank()) throw ProviderError("empty_response", partial = partial)
        return completion
    }
}

/** Drops reasoning blocks that precede the answer. The same tags later in the text are part of the artifact. */
private class VisibleContent {
    private val opening = listOf("<think>", "<reasoning>")
    private var closing: String? = null
    private var pending = ""
    private var leading = true

    fun take(chunk: String): String {
        if (!leading) return chunk
        var text = pending + chunk
        pending = ""
        while (true) {
            val end = closing
            if (end != null) {
                val at = text.indexOf(end, ignoreCase = true)
                if (at < 0) {
                    pending = text.takeLast(end.length - 1)
                    return ""
                }
                text = text.substring(at + end.length)
                closing = null
                continue
            }
            val visible = text.trimStart()
            val marker = opening.firstOrNull { visible.startsWith(it, ignoreCase = true) }
            if (marker != null) {
                closing = "</" + marker.drop(1)
                text = visible.substring(marker.length)
                continue
            }
            if (opening.any { it.startsWith(visible, ignoreCase = true) }) {
                pending = text
                return ""
            }
            leading = false
            return text
        }
    }

    fun flush(): String = if (closing == null) pending else ""
}

private fun JsonObject?.str(key: String): String? = (this?.get(key) as? JsonPrimitive)?.contentOrNull
private fun JsonObject?.int(key: String): Int? = str(key)?.toIntOrNull()?.takeIf { it >= 0 }
private fun JsonObject?.money(key: String): BigDecimal? =
    str(key)?.takeIf { it.length <= 40 }?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 && it.scale() in -8..25 }
