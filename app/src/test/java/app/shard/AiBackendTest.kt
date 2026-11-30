package app.shard

import app.shard.data.ai.AiConfig
import app.shard.data.ai.AiException
import app.shard.data.ai.AiProtocol
import app.shard.data.ai.AiProvider
import app.shard.data.ai.AiToolSpec
import app.shard.data.ai.AnthropicBackend
import app.shard.data.ai.ChatStreamAccumulator
import app.shard.data.ai.ClaudeModels
import app.shard.data.ai.OpenAiCompatBackend
import app.shard.data.ai.StopKind
import app.shard.data.ai.ToolResult
import app.shard.data.api.ShardJson
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.buildJsonObject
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

class AiBackendTest {

    private val server = MockWebServer()
    private val tools = listOf(
        AiToolSpec(
            name = "search_projects",
            description = "Search",
            properties = buildJsonObject { putJsonObject("query") { put("type", "string") } },
            required = listOf("query"),
        ),
    )

    @Before
    fun setUp() = server.start()

    @After
    fun tearDown() = server.close()

    private fun sse(body: String) = MockResponse(
        code = 200,
        headers = Headers.headersOf("Content-Type", "text/event-stream"),
        body = body,
    )

    // ---------------------------------------------------------------------------------------
    // OpenAI-compatible streaming
    // ---------------------------------------------------------------------------------------

    @Test
    fun `accumulator joins split tool call arguments and text`() {
        val acc = ChatStreamAccumulator(ShardJson)
        val lines = listOf(
            ": OPENROUTER PROCESSING",
            "",
            """data: {"choices":[{"index":0,"delta":{"role":"assistant","content":"Hi"}}]}""",
            """data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"id":"call_a","type":"function","function":{"name":"search_projects","arguments":""}}]}}]}""",
            """data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"{\"query\":"}}]}}]}""",
            """data: {"choices":[{"index":0,"delta":{"tool_calls":[{"index":0,"function":{"arguments":"\"sodium\"}"}}]}}]}""",
            """data: {"choices":[{"index":0,"delta":{},"finish_reason":"tool_calls"}]}""",
            "data: [DONE]",
        )
        val shown = lines.mapNotNull { acc.onLine(it) }
        assertEquals(listOf("Hi"), shown)
        assertTrue(acc.done)
        assertEquals("tool_calls", acc.finishReason)
        val call = acc.toolCalls().single()
        assertEquals("call_a", call.id)
        assertEquals("search_projects", call.name)
        assertEquals("""{"query":"sodium"}""", call.argumentsJson)
    }

    @Test
    fun `accumulator handles whole tool calls without indexes, as some providers send them`() {
        val acc = ChatStreamAccumulator(ShardJson)
        acc.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"id":"a","function":{"name":"search_projects","arguments":"{\"query\":\"x\"}"}},{"id":"b","function":{"name":"get_project","arguments":"{\"id\":\"y\",\"source\":\"modrinth\"}"}}]},"finish_reason":"tool_calls"}]}""")
        val calls = acc.toolCalls()
        assertEquals(listOf("a", "b"), calls.map { it.id })
        assertEquals(listOf("search_projects", "get_project"), calls.map { it.name })
    }

    @Test
    fun `accumulator keeps parallel calls that reuse index 0 apart`() {
        val acc = ChatStreamAccumulator(ShardJson)
        acc.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"a","function":{"name":"search_projects","arguments":"{}"}}]}}]}""")
        acc.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"b","function":{"name":"get_versions","arguments":"{}"}}]}}]}""")
        assertEquals(listOf("a", "b"), acc.toolCalls().map { it.id })
    }

    @Test
    fun `invalid tool arguments are passed on as null for the tool layer to reject`() {
        val acc = ChatStreamAccumulator(ShardJson)
        acc.onLine("""data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"a","function":{"name":"search_projects","arguments":"{\"query\": \"trunc"}}]},"finish_reason":"length"}]}""")
        assertNull(acc.toolCalls().single().argumentsJson)
        assertEquals("length", acc.finishReason)
    }

    @Test
    fun `accumulator reads plain JSON when a provider ignores streaming`() {
        val acc = ChatStreamAccumulator(ShardJson)
        """{"choices":[{"index":0,"message":{"role":"assistant","content":"Plain answer"},"finish_reason":"stop"}]}"""
            .lines().forEach { acc.onLine(it) }
        assertEquals("Plain answer", acc.finish())
        assertEquals("stop", acc.finishReason)
    }

    @Test
    fun `accumulator surfaces in-stream errors`() {
        val acc = ChatStreamAccumulator(ShardJson)
        acc.onLine("""data: {"error":{"message":"Model overloaded","code":529}}""")
        assertEquals("Model overloaded", acc.error)
    }

    @Test
    fun `openai backend streams a tool call then accepts its result`() = runTest {
        server.enqueue(
            sse(
                """
                data: {"choices":[{"delta":{"content":"Searching"}}]}

                data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_1","function":{"name":"search_projects","arguments":"{\"query\":\"shaders\"}"}}]},"finish_reason":"tool_calls"}]}

                data: [DONE]

                """.trimIndent(),
            ),
        )
        server.enqueue(sse("data: {\"choices\":[{\"delta\":{\"content\":\"Done.\"},\"finish_reason\":\"stop\"}]}\n\ndata: [DONE]\n\n"))
        val config = AiConfig(AiProvider.Custom, apiKey = "secret", model = "test-model", baseUrl = server.url("/v1/").toString())
        val backend = OpenAiCompatBackend(config, "system prompt", tools, OkHttpClient(), ShardJson)

        backend.addUserMessage("find shaders")
        val text = StringBuilder()
        val first = backend.step { text.append(it) }
        assertEquals(StopKind.ToolUse, first.stop)
        assertEquals("""{"query":"shaders"}""", first.toolCalls.single().argumentsJson)
        assertEquals("Searching", text.toString())

        val request = server.takeRequest()
        assertEquals("/v1/chat/completions", request.url.encodedPath)
        assertEquals("Bearer secret", request.headers["Authorization"])
        val body = ShardJson.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("test-model", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        assertEquals("system", body["messages"]!!.jsonArray[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("search_projects", body["tools"]!!.jsonArray[0].jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)

        backend.addToolResults(listOf(ToolResult("call_1", """{"results":[]}""", isError = false)))
        val second = backend.step { }
        assertEquals(StopKind.EndTurn, second.stop)
        val messages = ShardJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["messages"]!!.jsonArray
        val roles = messages.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("system", "user", "assistant", "tool"), roles)
        val assistant = messages[2].jsonObject
        assertEquals("call_1", (assistant["tool_calls"] as JsonArray)[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("call_1", messages[3].jsonObject["tool_call_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `openai backend turns HTTP errors into readable messages`() = runTest {
        server.enqueue(MockResponse(code = 401, body = """{"error":{"message":"Incorrect API key provided"}}"""))
        val config = AiConfig(AiProvider.Custom, apiKey = "bad", model = "m", baseUrl = server.url("/v1").toString())
        val backend = OpenAiCompatBackend(config, "", tools, OkHttpClient(), ShardJson)
        backend.addUserMessage("hi")
        try {
            backend.step { }
            fail("expected an error")
        } catch (e: AiException) {
            assertTrue(e.message!!, e.message!!.contains("rejected the API key"))
            assertTrue(e.message!!, e.message!!.contains("Incorrect API key provided"))
        }
    }

    @Test
    fun `model list drops non-chat models and Gemini's models prefix`() = runTest {
        server.enqueue(MockResponse(body = """{"object":"list","data":[{"id":"models/gemini-flash"},{"id":"text-embedding-3-small"},{"id":"whisper-1"},{"id":"chat-pro"}]}"""))
        val config = AiConfig(AiProvider.Custom, apiKey = "k", model = "", baseUrl = server.url("/v1").toString())
        val models = OpenAiCompatBackend(config, "", tools, OkHttpClient(), ShardJson).listModels()
        assertEquals(listOf("chat-pro", "gemini-flash"), models.map { it.id })
    }

    // ---------------------------------------------------------------------------------------
    // Anthropic (official SDK)
    // ---------------------------------------------------------------------------------------

    private val anthropicToolTurn = """
        event: message_start
        data: {"type":"message_start","message":{"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":12,"output_tokens":1}}}

        event: content_block_start
        data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

        event: ping
        data: {"type":"ping"}

        event: content_block_delta
        data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Let me check."}}

        event: content_block_stop
        data: {"type":"content_block_stop","index":0}

        event: content_block_start
        data: {"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"search_projects","input":{}}}

        event: content_block_delta
        data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"query\": \"perf"}}

        event: content_block_delta
        data: {"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"ormance\"}"}}

        event: content_block_stop
        data: {"type":"content_block_stop","index":1}

        event: message_delta
        data: {"type":"message_delta","delta":{"stop_reason":"tool_use","stop_sequence":null},"usage":{"output_tokens":24}}

        event: message_stop
        data: {"type":"message_stop"}

    """.trimIndent() + "\n\n"

    private val anthropicTextTurn = """
        event: message_start
        data: {"type":"message_start","message":{"id":"msg_2","type":"message","role":"assistant","model":"claude-opus-5-5","content":[],"stop_reason":null,"stop_sequence":null,"usage":{"input_tokens":40,"output_tokens":1}}}

        event: content_block_start
        data: {"type":"content_block_start","index":0,"content_block":{"type":"text","text":""}}

        event: content_block_delta
        data: {"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"Try **Sodium**."}}

        event: content_block_stop
        data: {"type":"content_block_stop","index":0}

        event: message_delta
        data: {"type":"message_delta","delta":{"stop_reason":"end_turn","stop_sequence":null},"usage":{"output_tokens":8}}

        event: message_stop
        data: {"type":"message_stop"}

    """.trimIndent() + "\n\n"

    private fun anthropicBackend(model: String = ClaudeModels.DEFAULT): AnthropicBackend {
        val client = AnthropicOkHttpClient.builder()
            .apiKey("sk-ant-api03-test")
            .baseUrl(server.url("/").toString().trimEnd('/'))
            .maxRetries(0)
            .build()
        return AnthropicBackend(AiConfig(AiProvider.Anthropic, "sk-ant-api03-test", model), "You are Shard AI.", tools, client)
    }

    @Test
    fun `claude request uses adaptive thinking, low effort, eager tool input and refusal fallbacks`() = runTest {
        server.enqueue(sse(anthropicToolTurn))
        server.enqueue(sse(anthropicTextTurn))
        val backend = anthropicBackend()
        backend.addUserMessage("fast mods?")
        val text = StringBuilder()
        val first = backend.step { text.append(it) }

        assertEquals("Let me check.", text.toString())
        assertEquals(StopKind.ToolUse, first.stop)
        val call = first.toolCalls.single()
        assertEquals("toolu_1", call.id)
        assertEquals("search_projects", call.name)
        assertEquals("performance", ShardJson.parseToJsonElement(call.argumentsJson!!).jsonObject["query"]!!.jsonPrimitive.content)

        val request = server.takeRequest()
        assertEquals("/v1/messages", request.url.encodedPath)
        // API version 2026-10-21: SDKs send API keys as a Bearer token.
        assertEquals("Bearer sk-ant-api03-test", request.headers["Authorization"])
        assertEquals("2026-10-21", request.headers["anthropic-version"])
        assertTrue(request.headers["anthropic-beta"].orEmpty().contains("server-side-fallback-2026-07-01"))
        val body = ShardJson.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("claude-opus-5-5", body["model"]!!.jsonPrimitive.content)
        assertEquals("true", body["stream"]!!.jsonPrimitive.content)
        assertEquals("default", body["fallbacks"]!!.jsonPrimitive.content)
        assertEquals("adaptive", body["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("low", body["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        val tool = body["tools"]!!.jsonArray.single().jsonObject
        assertEquals("true", tool["eager_input_streaming"]!!.jsonPrimitive.content)
        assertEquals("query", tool["input_schema"]!!.jsonObject["required"]!!.jsonArray.single().jsonPrimitive.content)

        // The tool result goes back with the assistant turn (including its tool_use) intact.
        backend.addToolResults(listOf(ToolResult("toolu_1", """{"results":[]}""", isError = false)))
        val second = backend.step { }
        assertEquals(StopKind.EndTurn, second.stop)
        val messages = ShardJson.parseToJsonElement(server.takeRequest().body!!.utf8()).jsonObject["messages"]!!.jsonArray
        assertEquals(listOf("user", "assistant", "user"), messages.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        val toolResult = (messages[2].jsonObject["content"] as JsonArray).single().jsonObject
        assertEquals("tool_result", toolResult["type"]!!.jsonPrimitive.content)
        assertEquals("toolu_1", toolResult["tool_use_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `older claude models get neither thinking, effort nor fallbacks`() = runTest {
        server.enqueue(sse(anthropicTextTurn))
        val backend = anthropicBackend(model = "claude-haiku-4-5")
        backend.addUserMessage("hi")
        backend.step { }
        val request = server.takeRequest()
        val body = ShardJson.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertFalse(body.containsKey("thinking"))
        assertFalse(body.containsKey("output_config"))
        assertFalse(body.containsKey("fallbacks"))
        assertEquals(8192, body["max_tokens"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `claude errors become readable and the history can be rolled back`() = runTest {
        server.enqueue(MockResponse(code = 401, body = """{"type":"error","error":{"type":"authentication_error","message":"invalid x-api-key"}}"""))
        val backend = anthropicBackend()
        val before = backend.snapshot()
        backend.addUserMessage("hi")
        try {
            backend.step { }
            fail("expected an error")
        } catch (e: AiException) {
            assertEquals("Anthropic rejected the API key.", e.message)
        }
        backend.restore(before)
        assertEquals(emptyList<Any>(), backend.snapshot())
    }

    @Test
    fun `provider detection and claude capabilities`() {
        assertEquals(AiProvider.Anthropic, AiProvider.detect("sk-ant-api03-xyz"))
        assertEquals(AiProvider.OpenRouter, AiProvider.detect("sk-or-v1-abc"))
        assertEquals(AiProvider.OpenAI, AiProvider.detect("sk-proj-abc"))
        assertEquals(AiProvider.Gemini, AiProvider.detect("AIzaSyExample"))
        assertEquals(AiProvider.Groq, AiProvider.detect("gsk_abc"))
        assertEquals(AiProvider.XAI, AiProvider.detect("xai-abc"))
        assertNull(AiProvider.detect("0123456789abcdef"))
        assertTrue(ClaudeModels.isCurrent("claude-opus-5-5"))
        assertTrue(ClaudeModels.isCurrent("claude-haiku-5-5"))
        assertFalse(ClaudeModels.isCurrent("claude-haiku-4-5"))
        assertTrue(ClaudeModels.supportsFallbacks("claude-sonnet-5-5"))
        assertFalse(ClaudeModels.supportsFallbacks("claude-haiku-5-5"))
        assertEquals("https://generativelanguage.googleapis.com/v1beta", AiConfig(AiProvider.Gemini, "k", "m").endpoint)
        assertEquals(AiProtocol.Gemini, AiProvider.Gemini.protocol)
        assertEquals("https://example.com/v1", AiConfig(AiProvider.Custom, "k", "m", baseUrl = " https://example.com/v1/ ").endpoint)
    }

    @Test
    fun `closing a claude backend happens off the calling thread`() {
        // Closing evicts pooled TLS connections, which Android forbids on the main thread.
        val closedOn = java.util.concurrent.CompletableFuture<Thread>()
        val client = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(com.anthropic.client.AnthropicClient::class.java)) { _, method, _ ->
            if (method.name == "close") closedOn.complete(Thread.currentThread())
            null
        } as com.anthropic.client.AnthropicClient
        AnthropicBackend(AiConfig(AiProvider.Anthropic, "sk-ant-x", ClaudeModels.DEFAULT), "", tools, client).close()
        val thread = closedOn.get(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue("closed on ${thread.name}", thread != Thread.currentThread())
    }
}
