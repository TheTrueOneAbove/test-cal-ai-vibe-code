package app.shard.data.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Receives a turn's progress as it happens. Text may arrive on a background thread. */
interface TurnSink {
    fun text(delta: String)
    fun toolStarted(call: ToolCall)
    fun toolFinished(call: ToolCall, outcome: ToolOutcome)
    fun refusal(message: String)
    fun truncated()
}

/** Runs the tool loop for one conversation on top of a provider [LlmBackend]. */
class ShardAiSession(private val backend: LlmBackend, private val toolbox: ToolExecutor) {

    /**
     * Sends [userText] and keeps calling tools until the model answers. If the turn fails or is
     * cancelled, the provider history is rolled back so the next turn starts from a valid state.
     */
    suspend fun runTurn(userText: String, sink: TurnSink) {
        val before = backend.snapshot()
        try {
            backend.addUserMessage(userText)
            var round = 0
            while (true) {
                val result = backend.step(sink::text)
                when (result.stop) {
                    StopKind.EndTurn -> return
                    StopKind.Refusal -> {
                        backend.restore(before)
                        sink.refusal(result.refusalMessage ?: "The model declined to answer.")
                        return
                    }
                    StopKind.MaxTokens -> {
                        // A cut-off reply may end mid tool call, which the API would reject next time.
                        backend.restore(before)
                        sink.truncated()
                        return
                    }
                    StopKind.ToolUse -> {
                        round++
                        val results = if (round > MAX_TOOL_ROUNDS) {
                            result.toolCalls.map { call ->
                                val outcome = ToolOutcome(
                                    content = "Lookup limit reached for this question. Answer now with what you already found.",
                                    isError = true,
                                    label = "Lookup limit reached",
                                )
                                sink.toolFinished(call, outcome)
                                ToolResult(call.id, outcome.content, outcome.isError)
                            }
                        } else {
                            result.toolCalls.forEach(sink::toolStarted)
                            coroutineScope {
                                result.toolCalls.map { call ->
                                    async { call to toolbox.execute(call.name, call.argumentsJson) }
                                }.awaitAll()
                            }.map { (call, outcome) ->
                                sink.toolFinished(call, outcome)
                                ToolResult(call.id, outcome.content, outcome.isError)
                            }
                        }
                        backend.addToolResults(results)
                        if (round > MAX_TOOL_ROUNDS + 1) {
                            // The model keeps asking for tools; stop rather than loop.
                            backend.restore(before)
                            sink.truncated()
                            return
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            backend.restore(before)
            throw e
        } catch (e: Exception) {
            backend.restore(before)
            throw e
        }
    }

    fun close() = backend.close()

    companion object {
        const val MAX_TOOL_ROUNDS = 6
    }
}

object ShardAiPrompt {
    fun system(curseForgeConnected: Boolean, today: LocalDate = LocalDate.now()): String = buildString {
        appendLine("You are Shard AI, the assistant inside Shard, an Android app for browsing Minecraft mods, modpacks, resource packs, shaders, data packs and plugins on Modrinth and CurseForge.")
        appendLine("Help people find content, check compatibility (Minecraft version and loader such as Fabric, NeoForge, Forge or Quilt), compare options and plan setups.")
        appendLine()
        appendLine("How to work:")
        appendLine("- Look things up with the tools before recommending. Never invent project names, versions, download counts or compatibility; if the tools don't find something, say so.")
        appendLine("- Use Modrinth unless the user asks for CurseForge.")
        if (curseForgeConnected) {
            appendLine("- CurseForge is connected, so you can search it too.")
        } else {
            appendLine("- CurseForge is not connected. If the user wants CurseForge, tell them to add an API key in Settings → Accounts.")
        }
        appendLine("- Check versions with get_versions when the user names a Minecraft version or loader.")
        appendLine()
        appendLine("How to answer:")
        appendLine("- The reader is on a phone. Lead with the answer in a sentence or two, then a short bullet list if it helps. Bold project names. No tables or headings.")
        appendLine("- Projects you looked up appear as tappable cards under your reply, so you don't need to paste links.")
        appendLine("- You can't download or install anything. To get a file, the user opens the project and taps Download.")
        append("Today's date is ${today.format(DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.US))}.")
    }
}
