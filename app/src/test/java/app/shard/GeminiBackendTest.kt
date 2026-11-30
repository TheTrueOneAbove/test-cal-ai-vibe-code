package app.shard

import app.shard.data.ai.AiConfig
import app.shard.data.ai.AiException
import app.shard.data.ai.AiModel
import app.shard.data.ai.AiProvider
import app.shard.data.ai.AiToolSpec
import app.shard.data.ai.GeminiBackend
import app.shard.data.ai.GeminiModels
import app.shard.data.ai.GeminiStreamAccumulator
import app.shard.data.ai.StopKind
import app.shard.data.ai.ToolResult
import app.shard.data.ai.geminiSchema
import app.shard.data.api.ShardJson
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Headers
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class GeminiBackendTest {

    private val server = MockWebServer()
    private val tools = listOf(
        AiToolSpec(
            name = "search_projects",
            description = "Search",
            properties = buildJsonObject {
                putJsonObject("query") { put("type", "string") }
                putJsonObject("limit") { put("type", "integer"); put("minimum", 1); put("maximum", 10) }
            },
            required = listOf("query"),
        ),
    )
    private val config = AiConfig(AiProvider.Gemini, apiKey = "AIzaTestKey", model = "gemini-test-flash")

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun backend() = GeminiBackend(config, "system prompt", tools, OkHttpClient(), ShardJson, endpoint = server.url("/v1beta").toString())

    private fun sse(vararg chunks: String) = MockResponse(
        code = 200,
        headers = Headers.headersOf("Content-Type", "text/event-stream"),
        body = chunks.joinToString("") { "data: $it\r\n\r\n" },
    )

    @Test
    fun `streams a function call and sends the model turn back with its thought signature`() = runTest {
        server.enqueue(
            sse(
                """{"candidates":[{"content":{"role":"model","parts":[{"text":"Let me "}]}}]}""",
                """{"candidates":[{"content":{"role":"model","parts":[{"text":"search."}]}}]}""",
                """{"candidates":[{"content":{"role":"model","parts":[{"functionCall":{"name":"search_projects","args":{"query":"sodium"}},"thoughtSignature":"c2ln"}]},"finishReason":"STOP"}]}""",
            ),
        )
        server.enqueue(
            sse(
                """{"candidates":[{"content":{"role":"model","parts":[{"text":"Sodium is "}]}}]}""",
                """{"candidates":[{"content":{"role":"model","parts":[{"text":"a rendering mod."}]},"finishReason":"STOP"}]}""",
            ),
        )
        val backend = backend()
        backend.addUserMessage("find sodium")
        val text = StringBuilder()
        val first = backend.step { text.append(it) }
        assertEquals("Let me search.", text.toString())
        assertEquals(StopKind.ToolUse, first.stop)
        val call = first.toolCalls.single()
        assertEquals("search_projects", call.name)
        assertEquals("""{"query":"sodium"}""", call.argumentsJson)

        val request = server.takeRequest()
        assertEquals("/v1beta/models/gemini-test-flash:streamGenerateContent", request.url.encodedPath)
        assertEquals("sse", request.url.queryParameter("alt"))
        assertEquals("AIzaTestKey", request.headers["x-goog-api-key"])
        assertNull("the key must not be in the URL", request.url.queryParameter("key"))
        val body = ShardJson.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("system prompt", body["systemInstruction"]!!.jsonObject["parts"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val declaration = body["tools"]!!.jsonArray[0].jsonObject["functionDeclarations"]!!.jsonArray[0].jsonObject
        assertEquals("search_projects", declaration["name"]!!.jsonPrimitive.content)
        assertEquals("object", declaration["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content)

        backend.addToolResults(listOf(ToolResult(call.id, """{"hits":[]}""", isError = false)))
        val second = backend.step { }
        assertEquals(StopKind.EndTurn, second.stop)

        val contents = ShardJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["contents"]!!.jsonArray
        assertEquals(listOf("user", "model", "user"), contents.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        val modelParts = contents[1].jsonObject["parts"]!!.jsonArray.map { it.jsonObject }
        // Text chunks are joined; the call keeps its signature, unchanged.
        assertEquals("Let me search.", modelParts[0]["text"]!!.jsonPrimitive.content)
        assertEquals("c2ln", modelParts[1]["thoughtSignature"]!!.jsonPrimitive.content)
        assertEquals("sodium", modelParts[1]["functionCall"]!!.jsonObject["args"]!!.jsonObject["query"]!!.jsonPrimitive.content)
        val response = contents[2].jsonObject["parts"]!!.jsonArray[0].jsonObject["functionResponse"]!!.jsonObject
        assertEquals("search_projects", response["name"]!!.jsonPrimitive.content)
        assertFalse("no id unless Gemini sent one", response.containsKey("id"))
        assertTrue(response["response"]!!.jsonObject["output"]!!.jsonObject["hits"] != null)
    }

    @Test
    fun `call ids from Gemini are echoed and errors go back as errors`() = runTest {
        server.enqueue(
            sse("""{"candidates":[{"content":{"parts":[{"functionCall":{"id":"fc_7","name":"search_projects","args":{"query":"a"}}},{"functionCall":{"id":"fc_8","name":"search_projects","args":{"query":"b"}}}]},"finishReason":"STOP"}]}"""),
        )
        server.enqueue(sse("""{"candidates":[{"content":{"parts":[{"text":"ok"}]},"finishReason":"STOP"}]}"""))
        val backend = backend()
        backend.addUserMessage("compare")
        val calls = backend.step { }.toolCalls
        assertEquals(listOf("fc_7", "fc_8"), calls.map { it.id })
        backend.addToolResults(listOf(ToolResult("fc_7", "{}", false), ToolResult("fc_8", "Not found.", true)))
        backend.step { }
        server.takeRequest()
        val contents = ShardJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["contents"]!!.jsonArray
        val responses = contents.last().jsonObject["parts"]!!.jsonArray.map { it.jsonObject["functionResponse"]!!.jsonObject }
        assertEquals(listOf("fc_7", "fc_8"), responses.map { it["id"]!!.jsonPrimitive.content })
        assertEquals("Not found.", responses[1]["response"]!!.jsonObject["error"]!!.jsonPrimitive.content)
    }

    @Test
    fun `safety stops and blocked prompts become refusals`() = runTest {
        server.enqueue(sse("""{"candidates":[{"content":{"parts":[{"text":"Hmm"}]},"finishReason":"SAFETY"}]}"""))
        server.enqueue(sse("""{"promptFeedback":{"blockReason":"PROHIBITED_CONTENT"}}"""))
        val backend = backend()
        backend.addUserMessage("x")
        val first = backend.step { }
        assertEquals(StopKind.Refusal, first.stop)
        assertTrue(first.refusalMessage!!, first.refusalMessage!!.contains("safety"))
        val second = backend.step { }
        assertEquals(StopKind.Refusal, second.stop)
        assertTrue(second.refusalMessage!!, second.refusalMessage!!.contains("prohibited content"))
    }

    @Test
    fun `invalid keys and quota errors read well`() = runTest {
        server.enqueue(
            MockResponse(
                code = 400,
                body = """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""",
            ),
        )
        server.enqueue(MockResponse(code = 429, body = """{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED"}}"""))
        val backend = backend()
        try {
            backend.listModels()
            fail("expected an error")
        } catch (e: AiException) {
            assertTrue(e.message!!, e.message!!.contains("rejected the API key"))
        }
        backend.addUserMessage("hi")
        try {
            backend.step { }
            fail("expected an error")
        } catch (e: AiException) {
            assertTrue(e.message!!, e.message!!.contains("quota"))
            assertTrue(e.message!!, e.message!!.contains("Quota exceeded"))
        }
    }

    @Test
    fun `model list keeps chat models, newest first, across pages`() = runTest {
        server.enqueue(
            MockResponse(
                body = """{"models":[
                    {"name":"models/gemini-2.0-flash","displayName":"Gemini 2.0 Flash","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/text-embedding-004","supportedGenerationMethods":["embedContent"]},
                    {"name":"models/gemini-9.5-pro-preview","displayName":"Gemini 9.5 Pro Preview","supportedGenerationMethods":["generateContent"]},
                    {"name":"models/gemini-2.5-flash-preview-tts","supportedGenerationMethods":["generateContent"]}
                  ],"nextPageToken":"p2"}""",
            ),
        )
        server.enqueue(
            MockResponse(
                body = """{"models":[
                    {"name":"models/gemini-9.5-flash","displayName":"Gemini 9.5 Flash","supportedGenerationMethods":["generateContent","countTokens"]},
                    {"name":"models/gemma-3-27b-it","supportedGenerationMethods":["generateContent"]}
                  ]}""",
            ),
        )
        val models = backend().listModels()
        assertEquals(listOf("gemini-9.5-flash", "gemini-9.5-pro-preview", "gemini-2.0-flash"), models.map { it.id })
        assertEquals("Gemini 9.5 Flash", models[0].displayName)
        server.takeRequest()
        assertEquals("p2", server.takeRequest().url.queryParameter("pageToken"))
        assertEquals("gemini-9.5-flash", AiProvider.Gemini.suggestModel(models))
    }

    @Test
    fun `suggests the flash alias, else the newest stable flash`() {
        fun m(vararg ids: String) = ids.map { AiModel(it, it) }
        assertEquals("gemini-flash-latest", GeminiModels.suggest(m("gemini-9.0-pro", "gemini-flash-latest", "gemini-9.0-flash")))
        assertEquals("gemini-8.0-flash", GeminiModels.suggest(m("gemini-9.0-flash-preview", "gemini-8.0-flash", "gemini-9.0-flash-lite")))
        assertEquals("gemini-9.0-flash-preview", GeminiModels.suggest(m("gemini-9.0-flash-preview", "gemini-9.0-pro")))
        assertNull(GeminiModels.suggest(emptyList()))
    }

    @Test
    fun `schemas keep only what Gemini accepts`() {
        val schema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
            put("\$schema", "https://json-schema.org/draft/2020-12/schema")
            putJsonObject("properties") {
                putJsonObject("tags") {
                    put("type", "array")
                    putJsonObject("items") { put("type", "string"); put("pattern", "^[a-z]+$") }
                }
                putJsonObject("kind") { put("type", "string"); putJsonArray("enum") { add(kotlinx.serialization.json.JsonPrimitive("mod")) } }
            }
            putJsonArray("required") { add(kotlinx.serialization.json.JsonPrimitive("kind")) }
        }
        val cleaned = geminiSchema(schema)
        assertEquals(setOf("type", "properties", "required"), cleaned.keys)
        val tags = cleaned["properties"]!!.jsonObject["tags"]!!.jsonObject
        assertEquals(setOf("type"), (tags["items"] as JsonObject).keys)
        assertEquals("mod", cleaned["properties"]!!.jsonObject["kind"]!!.jsonObject["enum"]!!.jsonArray[0].jsonPrimitive.content)
    }

    @Test
    fun `accumulator reads a plain JSON array when the server ignores SSE`() {
        val acc = GeminiStreamAccumulator(ShardJson)
        """[{"candidates":[{"content":{"parts":[{"text":"Hel"}]}}]},
            {"candidates":[{"content":{"parts":[{"text":"lo","thoughtSignature":"s"}]},"finishReason":"STOP"}]}]""".lines().forEach { acc.onLine(it) }
        assertEquals("Hello", acc.finish())
        assertEquals("STOP", acc.finishReason)
        // The signed part is not merged into the plain one before it.
        assertEquals(2, acc.modelParts().size)
    }

    @Test
    fun `thought summaries are not shown as reply text`() {
        val acc = GeminiStreamAccumulator(ShardJson)
        assertNull(acc.onLine("""data: {"candidates":[{"content":{"parts":[{"text":"thinking...","thought":true}]}}]}"""))
        assertEquals("Answer", acc.onLine("""data: {"candidates":[{"content":{"parts":[{"text":"Answer"}]}}]}"""))
    }
}
