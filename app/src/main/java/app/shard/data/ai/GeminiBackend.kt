package app.shard.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

/**
 * Google Gemini through its native API (`generativelanguage.googleapis.com`), streamed.
 *
 * The model's turns go back into the history exactly as they arrived, so the thought signatures
 * that newer Gemini models attach to function calls are returned with them, as the API requires.
 */
class GeminiBackend(
    private val config: AiConfig,
    private val systemPrompt: String,
    tools: List<AiToolSpec>,
    private val http: OkHttpClient,
    private val json: Json,
    /** Base URL of the API; only tests point it elsewhere. */
    private val endpoint: String = config.endpoint,
) : LlmBackend {

    private val history = mutableListOf<JsonObject>()

    /** Function name (and Gemini's own call id, if it sent one) for each call of the last step. */
    private var lastCalls: Map<String, Pair<String, String?>> = emptyMap()

    private val toolsJson: JsonArray? = if (tools.isEmpty()) null else buildJsonArray {
        addJsonObject {
            putJsonArray("functionDeclarations") {
                tools.forEach { spec ->
                    addJsonObject {
                        put("name", spec.name)
                        put("description", spec.description)
                        put("parameters", geminiSchema(spec.inputSchema))
                    }
                }
            }
        }
    }

    private val model: String get() = config.model.trim().removePrefix("models/")

    override fun addUserMessage(text: String) {
        history += buildJsonObject {
            put("role", "user")
            putJsonArray("parts") { addJsonObject { put("text", text) } }
        }
    }

    override fun addToolResults(results: List<ToolResult>) {
        if (results.isEmpty()) return
        history += buildJsonObject {
            put("role", "user")
            putJsonArray("parts") {
                results.forEach { r ->
                    val (name, apiId) = lastCalls[r.callId] ?: (r.callId to null)
                    addJsonObject {
                        putJsonObject("functionResponse") {
                            put("name", name)
                            if (apiId != null) put("id", apiId)
                            putJsonObject("response") {
                                if (r.isError) {
                                    put("error", r.content)
                                } else {
                                    put("output", runCatching { json.parseToJsonElement(r.content) }.getOrElse { JsonPrimitive(r.content) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun snapshot(): Any = history.toList() to lastCalls

    @Suppress("UNCHECKED_CAST")
    override fun restore(snapshot: Any) {
        val (saved, calls) = snapshot as Pair<List<JsonObject>, Map<String, Pair<String, String?>>>
        history.clear()
        history += saved
        lastCalls = calls
    }

    override suspend fun step(onText: (String) -> Unit): StepResult {
        val body = buildJsonObject {
            if (systemPrompt.isNotBlank()) {
                putJsonObject("systemInstruction") { putJsonArray("parts") { addJsonObject { put("text", systemPrompt) } } }
            }
            put("contents", JsonArray(history.toList()))
            toolsJson?.let { put("tools", it) }
        }
        val accumulator = GeminiStreamAccumulator(json)
        try {
            val url = url("models/$model:streamGenerateContent").newBuilder().addQueryParameter("alt", "sse").build()
            val request = authorized(Request.Builder().url(url))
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
                    }
                    accumulator.finish()?.let(onText)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: AiException) {
            throw e
        } catch (e: IOException) {
            throw AiException("Couldn't reach Google Gemini. Check your connection.", e)
        } catch (e: IllegalArgumentException) {
            throw AiException("Gemini can't use the model name “$model”, or the API key contains characters that aren't allowed.", e)
        } catch (e: Throwable) {
            throw AiException("Something went wrong talking to Google Gemini: ${e.message ?: e::class.java.simpleName}", e)
        }

        accumulator.error?.let { throw AiException("Google Gemini: $it") }
        accumulator.blockReason?.let { reason ->
            return StepResult(StopKind.Refusal, emptyList(), "Gemini blocked this request (${reason.readable()}). Try rephrasing it.")
        }

        val parts = accumulator.modelParts()
        val calls = mutableListOf<ToolCall>()
        val names = mutableMapOf<String, Pair<String, String?>>()
        parts.forEach { part ->
            val call = part["functionCall"] as? JsonObject ?: return@forEach
            val name = (call["name"] as? JsonPrimitive)?.contentOrNull ?: return@forEach
            val apiId = (call["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
            val id = apiId ?: "gemini_call_${calls.size}"
            val args = call["args"]
            names[id] = name to apiId
            calls += ToolCall(id = id, name = name, argumentsJson = if (args == null) "{}" else (args as? JsonObject)?.toString())
        }

        val finish = accumulator.finishReason
        when (finish) {
            "MAX_TOKENS" -> return StepResult(StopKind.MaxTokens, emptyList())
            "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII", "IMAGE_SAFETY", "LANGUAGE" ->
                return StepResult(StopKind.Refusal, emptyList(), refusalMessage(finish))
            "MALFORMED_FUNCTION_CALL", "UNEXPECTED_TOOL_CALL", "TOO_MANY_TOOL_CALLS" ->
                throw AiException("Gemini made a lookup request Shard couldn't run. Try asking again, or pick another Gemini model.")
        }

        // A turn always needs at least one part; an empty reply still has to keep the turns valid.
        history += buildJsonObject {
            put("role", "model")
            put("parts", if (parts.isEmpty()) buildJsonArray { addJsonObject { put("text", " ") } } else JsonArray(parts))
        }
        lastCalls = names
        return if (calls.isNotEmpty()) StepResult(StopKind.ToolUse, calls) else StepResult(StopKind.EndTurn, emptyList())
    }

    override suspend fun listModels(): List<AiModel> = try {
        blockingIo {
            val found = mutableListOf<AiModel>()
            var pageToken: String? = null
            var pages = 0
            do {
                val url = url("models").newBuilder()
                    .addQueryParameter("pageSize", "1000")
                    .apply { pageToken?.let { addQueryParameter("pageToken", it) } }
                    .build()
                http.newCall(authorized(Request.Builder().url(url)).get().build()).execute().use { response ->
                    if (!response.isSuccessful) throw AiException(errorMessage(response))
                    val root = json.parseToJsonElement(response.body.string()) as? JsonObject
                        ?: throw AiException("Google Gemini returned a model list Shard couldn't read. You can type a model name instead.")
                    (root["models"] as? JsonArray).orEmpty().forEach { item ->
                        val obj = item as? JsonObject ?: return@forEach
                        val id = (obj["name"] as? JsonPrimitive)?.contentOrNull?.removePrefix("models/") ?: return@forEach
                        val methods = (obj["supportedGenerationMethods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        if (methods != null && "generateContent" !in methods) return@forEach
                        if (!GeminiModels.isChatModel(id)) return@forEach
                        val display = (obj["displayName"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: id
                        found += AiModel(id, display)
                    }
                    pageToken = (root["nextPageToken"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }
                }
            } while (pageToken != null && ++pages < 5)
            GeminiModels.sorted(found.distinctBy { it.id })
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: AiException) {
        throw e
    } catch (e: IOException) {
        throw AiException("Couldn't reach Google Gemini. Check your connection.", e)
    } catch (e: IllegalArgumentException) {
        throw AiException("That API key contains characters that aren't allowed. Copy it again from Google AI Studio.", e)
    } catch (e: Throwable) {
        throw AiException("Google Gemini returned a model list Shard couldn't read. You can type a model name instead.", e)
    }

    private fun url(path: String): HttpUrl = "${endpoint.trimEnd('/')}/$path".toHttpUrl()

    private fun authorized(builder: Request.Builder): Request.Builder = builder.header("x-goog-api-key", config.apiKey)

    private fun errorMessage(response: Response): String {
        val raw = runCatching { response.body.string() }.getOrDefault("")
        val detail = runCatching { extractError(json.parseToJsonElement(raw)) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val keyRejected = detail != null && ("API key not valid" in detail || "API_KEY_INVALID" in raw)
        return when {
            keyRejected || response.code == 401 -> "Google rejected the API key. Copy it again from Google AI Studio."
            response.code == 403 -> "This key isn't allowed to use the Gemini API." + (detail?.let { " ($it)" } ?: "")
            response.code == 404 -> "Gemini couldn't find the model “$model”. Load the model list and pick another." + (detail?.let { " ($it)" } ?: "")
            response.code == 429 -> "Gemini's rate limit or quota for this key was reached. Wait a minute and try again." + (detail?.let { " ($it)" } ?: "")
            response.code >= 500 -> "Google Gemini is having trouble (${response.code}). Try again in a moment."
            else -> "Google Gemini returned an error (${response.code})" + (detail?.let { ": $it" } ?: ".")
        }
    }

    private fun refusalMessage(reason: String): String = when (reason) {
        "SAFETY" -> "Gemini's safety filter stopped this reply. Try rephrasing the question."
        "RECITATION" -> "Gemini stopped because the reply was too close to existing published text."
        else -> "Gemini stopped this reply (${reason.readable()})."
    }

    private fun String.readable() = lowercase().replace('_', ' ')

    private companion object {
        val JSON_TYPE = "application/json".toMediaType()
    }
}

/** Which Gemini models suit a chat with tools, and which to suggest. */
object GeminiModels {
    private val notForChat = listOf(
        "embedding", "embed", "aqa", "imagen", "veo", "image", "tts", "audio", "live", "robotics",
        "computer-use", "learnlm", "gemma",
    )
    private val version = Regex("""gemini-(\d+(?:\.\d+)?)""")

    fun isChatModel(id: String): Boolean {
        val lower = id.lowercase()
        return lower.startsWith("gemini") && notForChat.none { it in lower }
    }

    /** Newest first; the "latest" aliases and stable releases ahead of previews. */
    fun sorted(models: List<AiModel>): List<AiModel> = models.sortedWith(
        compareByDescending<AiModel> { "latest" in it.id }
            .thenByDescending { versionOf(it.id) }
            .thenBy { if (isStable(it.id)) 0 else 1 }
            .thenBy { tierRank(it.id) }
            .thenBy { it.id },
    )

    /** A fast, capable default: the Flash alias if the key has it, else the newest stable Flash. */
    fun suggest(models: List<AiModel>): String? {
        val ids = models.map { it.id }
        ids.firstOrNull { it == "gemini-flash-latest" }?.let { return it }
        val flash = ids.filter { "flash" in it && "lite" !in it }
        return flash.filter(::isStable).maxByOrNull(::versionOf)
            ?: flash.maxByOrNull(::versionOf)
            ?: ids.firstOrNull()
    }

    private fun versionOf(id: String): Double = version.find(id)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

    private fun isStable(id: String) = listOf("preview", "exp", "experimental").none { it in id }

    private fun tierRank(id: String) = when {
        "pro" in id -> 0
        "flash" in id && "lite" !in id -> 1
        else -> 2
    }
}

/**
 * Converts a JSON Schema into the subset Gemini's function declarations accept (OpenAPI-style),
 * dropping keywords it would reject.
 */
internal fun geminiSchema(schema: JsonObject): JsonObject = buildJsonObject {
    schema.forEach { (key, value) ->
        when (key) {
            "properties" -> (value as? JsonObject)?.let { props ->
                putJsonObject("properties") {
                    props.forEach { (name, sub) -> (sub as? JsonObject)?.let { put(name, geminiSchema(it)) } }
                }
            }
            "items" -> (value as? JsonObject)?.let { put("items", geminiSchema(it)) }
            "anyOf" -> (value as? JsonArray)?.let { options ->
                putJsonArray("anyOf") { options.forEach { option -> (option as? JsonObject)?.let { add(geminiSchema(it)) } } }
            }
            in GEMINI_SCHEMA_KEYS -> put(key, value)
        }
    }
}

private val GEMINI_SCHEMA_KEYS = setOf(
    "type", "format", "description", "nullable", "enum", "required", "minimum", "maximum",
    "minItems", "maxItems", "minLength", "maxLength", "title",
)

/**
 * Collects a streamed `streamGenerateContent` response (SSE, or a plain JSON array if the server
 * ignores `alt=sse`): the model's parts in order, its text, and how the reply ended.
 */
class GeminiStreamAccumulator(private val json: Json) {

    private val parts = mutableListOf<JsonObject>()
    private val plainBody = StringBuilder()
    private var sawSse = false

    var finishReason: String? = null
        private set
    var blockReason: String? = null
        private set
    var error: String? = null
        private set

    /** Feeds one line; returns new text to show, if any. */
    fun onLine(rawLine: String): String? {
        val line = rawLine.trimEnd('\r')
        if (line.isEmpty() || line.startsWith(":")) return null
        if (!line.startsWith("data:")) {
            if (!sawSse && !line.startsWith("event:") && !line.startsWith("id:") && !line.startsWith("retry:")) {
                plainBody.append(line).append('\n')
            }
            return null
        }
        sawSse = true
        val chunk = runCatching { json.parseToJsonElement(line.removePrefix("data:").trim()) }.getOrNull() ?: return null
        return consume(chunk)
    }

    /** Call once the body has been read; handles non-streamed responses. Returns their text, if any. */
    fun finish(): String? {
        if (sawSse || plainBody.isBlank()) return null
        val element = runCatching { json.parseToJsonElement(plainBody.toString()) }.getOrNull() ?: return null
        return consume(element)
    }

    /**
     * The model's turn as it should go back to the API: every part as received, except that runs
     * of plain text are joined (parts carrying a thought signature or a call are never merged).
     */
    fun modelParts(): List<JsonObject> {
        val merged = mutableListOf<JsonObject>()
        for (part in parts) {
            val previous = merged.lastOrNull()
            if (previous != null && part.isPlainText() && previous.isPlainText() && part.isThought() == previous.isThought()) {
                val text = previous.text() + part.text()
                merged[merged.lastIndex] = JsonObject(previous + ("text" to JsonPrimitive(text)))
            } else {
                merged += part
            }
        }
        return merged.filter { it.isNotEmpty() && !(it.isPlainText() && it.text().isEmpty()) }
    }

    private fun consume(element: JsonElement): String? = when (element) {
        is JsonArray -> element.mapNotNull { consume(it) }.joinToString("").ifEmpty { null }
        is JsonObject -> consumeResponse(element)
        else -> null
    }

    private fun consumeResponse(obj: JsonObject): String? {
        (obj["error"] as? JsonObject)?.let { e ->
            error = (e["message"] as? JsonPrimitive)?.contentOrNull ?: e.toString()
            return null
        }
        ((obj["promptFeedback"] as? JsonObject)?.get("blockReason") as? JsonPrimitive)?.contentOrNull?.let {
            if (it != "BLOCK_REASON_UNSPECIFIED") blockReason = it
        }
        val candidate = (obj["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        (candidate["finishReason"] as? JsonPrimitive)?.contentOrNull?.let { finishReason = it }
        val newParts = ((candidate["content"] as? JsonObject)?.get("parts") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val text = StringBuilder()
        newParts.forEach { part ->
            parts += part
            if (!part.isThought()) (part["text"] as? JsonPrimitive)?.contentOrNull?.let(text::append)
        }
        return text.toString().ifEmpty { null }
    }

    private fun JsonObject.isThought() = (this["thought"] as? JsonPrimitive)?.contentOrNull == "true"

    private fun JsonObject.isPlainText() = keys.all { it == "text" || it == "thought" } && containsKey("text")

    private fun JsonObject.text() = (this["text"] as? JsonPrimitive)?.contentOrNull.orEmpty()
}
