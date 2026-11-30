package app.shard

import app.shard.data.ai.AiModel
import app.shard.data.ai.LlmBackend
import app.shard.data.ai.ShardAiSession
import app.shard.data.ai.StepResult
import app.shard.data.ai.StopKind
import app.shard.data.ai.ToolCall
import app.shard.data.ai.ToolExecutor
import app.shard.data.ai.ToolOutcome
import app.shard.data.ai.ToolResult
import app.shard.data.ai.TurnSink
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ShardAiSessionTest {

    /** Scripted backend: returns the given steps in order and records history operations. */
    private class FakeBackend(private val steps: MutableList<() -> StepResult>) : LlmBackend {
        val history = mutableListOf<String>()
        override fun addUserMessage(text: String) { history += "user:$text" }
        override fun addToolResults(results: List<ToolResult>) { history += "results:" + results.joinToString { "${it.callId}=${it.isError}" } }
        override suspend fun step(onText: (String) -> Unit): StepResult {
            val result = steps.removeAt(0)()
            history += "assistant:${result.stop}"
            onText("x")
            return result
        }
        override fun snapshot(): Any = history.toList()
        @Suppress("UNCHECKED_CAST")
        override fun restore(snapshot: Any) { history.clear(); history += snapshot as List<String> }
        override suspend fun listModels(): List<AiModel> = emptyList()
    }

    private class RecordingSink : TurnSink {
        val events = mutableListOf<String>()
        override fun text(delta: String) { events += "text" }
        override fun toolStarted(call: ToolCall) { events += "start:${call.name}" }
        override fun toolFinished(call: ToolCall, outcome: ToolOutcome) { events += "done:${call.name}:${outcome.isError}" }
        override fun refusal(message: String) { events += "refusal" }
        override fun truncated() { events += "truncated" }
    }

    private val okTools = ToolExecutor { name, _ -> ToolOutcome("{}", isError = false, label = name) }

    @Test
    fun `runs tools in parallel then lets the model answer`() = runTest {
        val backend = FakeBackend(
            mutableListOf(
                { StepResult(StopKind.ToolUse, listOf(ToolCall("1", "search_projects", "{}"), ToolCall("2", "get_project", "{}"))) },
                { StepResult(StopKind.EndTurn, emptyList()) },
            ),
        )
        val sink = RecordingSink()
        ShardAiSession(backend, okTools).runTurn("hi", sink)
        assertEquals(listOf("user:hi", "assistant:ToolUse", "results:1=false, 2=false", "assistant:EndTurn"), backend.history)
        assertTrue(sink.events.containsAll(listOf("start:search_projects", "start:get_project", "done:search_projects:false", "done:get_project:false")))
    }

    @Test
    fun `a failure rolls the history back so the next turn is valid`() = runTest {
        val backend = FakeBackend(
            mutableListOf(
                { StepResult(StopKind.ToolUse, listOf(ToolCall("1", "search_projects", "{}"))) },
                { throw IllegalStateException("network down") },
            ),
        )
        backend.history += "user:earlier"
        try {
            ShardAiSession(backend, okTools).runTurn("hi", RecordingSink())
            fail("expected the error to propagate")
        } catch (e: IllegalStateException) {
            assertEquals("network down", e.message)
        }
        assertEquals(listOf("user:earlier"), backend.history)
    }

    @Test
    fun `refusals and truncation are reported and rolled back`() = runTest {
        val refused = FakeBackend(mutableListOf({ StepResult(StopKind.Refusal, emptyList(), "no") }))
        val sink = RecordingSink()
        ShardAiSession(refused, okTools).runTurn("hi", sink)
        assertTrue("refusal" in sink.events)
        assertEquals(emptyList<String>(), refused.history)

        val cut = FakeBackend(mutableListOf({ StepResult(StopKind.MaxTokens, emptyList()) }))
        val sink2 = RecordingSink()
        ShardAiSession(cut, okTools).runTurn("hi", sink2)
        assertTrue("truncated" in sink2.events)
        assertEquals(emptyList<String>(), cut.history)
    }

    @Test
    fun `a model that never stops calling tools is cut off`() = runTest {
        val endless = FakeBackend(MutableList(20) { { StepResult(StopKind.ToolUse, listOf(ToolCall("c", "search_projects", "{}"))) } })
        val sink = RecordingSink()
        ShardAiSession(endless, okTools).runTurn("hi", sink)
        assertTrue("truncated" in sink.events)
        // Six real rounds of tools ran before the limit kicked in.
        assertEquals(ShardAiSession.MAX_TOOL_ROUNDS, sink.events.count { it == "start:search_projects" })
        assertEquals(emptyList<String>(), endless.history)
    }
}
