package app.shard.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Any provider with an OpenAI-style Chat Completions endpoint (OpenAI, Gemini's OpenAI
 * compatibility layer, OpenRouter, Groq, xAI, Mistral, DeepSeek, self-hosted servers...).
 */
class OpenAiCompatBackend(
    private val config: AiConfig,
    private val systemPrompt: String,
    tools: List<AiToolSpec>,
    private val http: OkHttpClient,
    private val json: Json,
) : LlmBackend {

    private val history = mutableListOf<JsonObject>()

    private val toolsJson = JsonArray(
        tools.map { spec ->
            buildJsonObject {
                put("type", "function")
                putJsonObject("function") {
                    put("name", spec.name)
                    put("description", spec.description)
                    put("parameters", spec.inputSchema)
                }
            }
        },
    )

    override fun addUserMessage(text: String) {
        history += buildJsonObject {
            put("role", "user")
            put("content", text)
        }
    }

    override fun addToolResults(results: List<ToolResult>) {
        results.forEach { r ->
            history += buildJsonObject {
                put("role", "tool")
                put("tool_call_id", r.callId)
                put("content", if (r.isError) "Error: ${r.content}" else r.content)
            }
        }
    }

    override fun snapshot(): Any = history.toList()

    @Suppress("UNCHECKED_CAST")
    override fun restore(snapshot: Any) {
        history.clear()
        history += snapshot as List<JsonObject>
    }

    override suspend fun step(onText: (String) -> Unit): StepResult {
        val body = buildJsonObject {
            put("model", config.model)
            put("stream", true)
            putJsonArray("messages") {
                add(buildJsonObject { put("role", "system"); put("content", systemPrompt) })
                history.forEach { add(it) }
            }
            put("tools", toolsJson)
        }
        val accumulator = ChatStreamAccumulator(json)
        try {
            val request = authorized(Request.Builder().url("${config.endpoint}/chat/completions"))
                .header("Accept", "text/event-stream")
                .post(body.toString().toRequestBody(JSON_TYPE))
                .build()
            val call = http.newCall(request)
            blockingIo(onCancel = call::cancel) { isCancelled ->
                call.execute().use { response ->
                    if (!response.isSuccessful) throw AiException(errorMessage(response))
                    val source = response.body.source()
                    while (!isCancelled()) {
                        val line = source.readUtf8Line() ?: break
                        accumulator.onLine(line)?.let { if (!isCancelled()) onText(it) }
                        if (accumulator.done) break
                    }
                    accumulator.finish()?.let(onText)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException("Couldn't reach ${config.provider.label}. Check your connection.", e)
        } catch (e: Throwable) {
            throw AiException("Something went wrong talking to ${config.provider.label}: ${e.message ?: e::class.java.simpleName}", e)
        }

        accumulator.error?.let { throw AiException("${config.provider.label}: $it") }

        val calls = accumulator.toolCalls()
        history += buildJsonObject {
            put("role", "assistant")
            put("content", accumulator.text.toString())
            if (calls.isNotEmpty()) {
                putJsonArray("tool_calls") {
                    calls.forEach { call ->
                        add(buildJsonObject {
                            put("id", call.id)
                            put("type", "function")
                            putJsonObject("function") {
                                put("name", call.name)
                                put("arguments", call.argumentsJson ?: "{}")
                            }
                        })
                    }
                }
            }
        }
        return when {
            accumulator.finishReason == "content_filter" ->
                StepResult(StopKind.Refusal, emptyList(), "${config.provider.label}'s safety filter blocked this response.")
            accumulator.finishReason == "length" -> StepResult(StopKind.MaxTokens, emptyList())
            calls.isNotEmpty() -> StepResult(StopKind.ToolUse, calls)
            else -> StepResult(StopKind.EndTurn, emptyList())
        }
    }

    override suspend fun listModels(): List<AiModel> = try {
        val request = authorized(Request.Builder().url("${config.endpoint}/models")).get().build()
        val call = http.newCall(request)
        blockingIo(onCancel = call::cancel) {
            call.execute().use { response ->
                if (!response.isSuccessful) throw AiException(errorMessage(response))
                val root = json.parseToJsonElement(response.body.string()).jsonObject
                val data = root["data"] as? JsonArray ?: root["models"] as? JsonArray ?: JsonArray(emptyList())
                data.mapNotNull { item ->
                    val obj = item as? JsonObject ?: return@mapNotNull null
                    val id = (obj["id"] as? JsonPrimitive)?.contentOrNull ?: (obj["name"] as? JsonPrimitive)?.contentOrNull
                    id?.removePrefix("models/")
                }
                    .filter { id -> NON_CHAT.none { it in id.lowercase() } }
                    .distinct()
                    .sorted()
                    .map { AiModel(it, it) }
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiException) {
        throw e
    } catch (e: IOException) {
        throw AiException("Couldn't reach ${config.provider.label}. Check your connection and the endpoint URL.", e)
    } catch (e: IllegalArgumentException) {
        throw AiException("That endpoint URL or API key isn't valid. Check for typos or extra characters.", e)
    } catch (e: Throwable) {
        throw AiException("${config.provider.label} returned a model list Shard couldn't read. You can type a model name instead.", e)
    }

    private fun authorized(builder: Request.Builder): Request.Builder = builder
        .header("Authorization", "Bearer ${config.apiKey}")
        .apply { if (config.provider == AiProvider.OpenRouter) header("X-Title", "Shard") }

    private fun errorMessage(response: Response): String {
        val raw = runCatching { response.body.string() }.getOrDefault("")
        val detail = runCatching { extractError(json.parseToJsonElement(raw)) }.getOrNull()
        val who = config.provider.label
        return when (response.code) {
            401, 403 -> "$who rejected the API key." + (detail?.let { " ($it)" } ?: "")
            404 -> "$who couldn't find that model or endpoint." + (detail?.let { " ($it)" } ?: "")
            429 -> "$who is rate limiting requests or the account is out of credit." + (detail?.let { " ($it)" } ?: "")
            else -> "$who returned an error (${response.code})" + (detail?.let { ": $it" } ?: ".")
        }
    }

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()
        val NON_CHAT = listOf(
            "embed", "whisper", "tts", "dall-e", "davinci", "babbage", "moderation", "transcribe",
            "image", "audio", "realtime", "rerank", "guard", "veo", "imagen", "sora",
        )
    }
}

/** Pulls a human-readable message out of the many error shapes providers use. */
internal fun extractError(element: JsonElement): String? = when (element) {
    is JsonArray -> element.firstOrNull()?.let(::extractError)
    is JsonObject -> {
        val error = element["error"]
        when {
            error is JsonObject -> (error["message"] as? JsonPrimitive)?.contentOrNull
            error is JsonPrimitive -> error.contentOrNull
            else -> (element["message"] as? JsonPrimitive)?.contentOrNull
        }
    }
    else -> null
}

/**
 * Accumulates a streamed (SSE) or plain Chat Completions response. Tolerates comment lines,
 * missing tool-call indexes, whole tool calls in one chunk, and providers that ignore `stream`.
 */
class ChatStreamAccumulator(private val json: Json) {

    private class PartialCall {
        var id: String? = null
        var name: String = ""
        val arguments = StringBuilder()
    }

    val text = StringBuilder()
    var finishReason: String? = null
        private set
    var error: String? = null
        private set
    var done = false
        private set

    private val calls = sortedMapOf<Int, PartialCall>()
    private val plainBody = StringBuilder()
    private var sawSse = false

    /** Feeds one line; returns new text to show, if any. */
    fun onLine(rawLine: String): String? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty() || line.startsWith(":")) return null
        if (!line.startsWith("data:")) {
            // Not SSE: a provider that answered with a plain JSON body.
            if (!sawSse && !line.startsWith("event:") && !line.startsWith("id:") && !line.startsWith("retry:")) {
                plainBody.append(line).append('\n')
            }
            return null
        }
        sawSse = true
        val payload = line.removePrefix("data:").trim()
        if (payload == "[DONE]") {
            done = true
            return null
        }
        val obj = runCatching { json.parseToJsonElement(payload) as? JsonObject }.getOrNull() ?: return null
        return consume(obj, streaming = true)
    }

    /** Call once the body has been read; handles non-streamed responses. Returns their text, if any. */
    fun finish(): String? {
        if (sawSse || plainBody.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(plainBody.toString()) as? JsonObject }.getOrNull() ?: return null
        return consume(obj, streaming = false)
    }

    private fun consume(obj: JsonObject, streaming: Boolean): String? {
        if (obj["error"] != null) {
            error = extractError(obj) ?: obj["error"].toString()
            return null
        }
        val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        (choice["finish_reason"] as? JsonPrimitive)?.contentOrNull?.let { finishReason = it }
        val delta = (if (streaming) choice["delta"] else choice["message"]) as? JsonObject
            ?: (choice["delta"] ?: choice["message"]) as? JsonObject
            ?: return null
        (delta["tool_calls"] as? JsonArray)?.forEach { item -> (item as? JsonObject)?.let(::mergeToolCall) }
        val content = (delta["content"] as? JsonPrimitive)?.contentOrNull
        if (!content.isNullOrEmpty()) {
            text.append(content)
            return content
        }
        return null
    }

    private fun mergeToolCall(item: JsonObject) {
        val id = (item["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
        val function = item["function"] as? JsonObject
        val name = (function?.get("name") as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
        val args = (function?.get("arguments") as? JsonPrimitive)?.contentOrNull
            ?: function?.get("arguments")?.takeIf { it is JsonObject }?.toString()
        var index = (item["index"] as? JsonPrimitive)?.intOrNull
            ?: if (id != null || name != null) nextIndex() else (lastIndex() ?: 0)
        // Some providers reuse index 0 for parallel calls; a different id means a new call.
        val existing = calls[index]
        if (existing?.id != null && id != null && existing.id != id) index = nextIndex()
        val call = calls.getOrPut(index) { PartialCall() }
        if (id != null) call.id = id
        if (name != null && call.name.isEmpty()) call.name = name
        if (args != null) call.arguments.append(args)
    }

    fun toolCalls(): List<ToolCall> = calls.values
        .filter { it.name.isNotEmpty() }
        .mapIndexed { i, c ->
            val raw = c.arguments.toString().ifBlank { "{}" }
            val valid = runCatching { json.parseToJsonElement(raw) is JsonObject }.getOrDefault(false)
            ToolCall(id = c.id ?: "call_$i", name = c.name, argumentsJson = if (valid) raw else null)
        }

    private fun lastIndex(): Int? = if (calls.isEmpty()) null else calls.lastKey()

    private fun nextIndex(): Int = (lastIndex() ?: -1) + 1
}
