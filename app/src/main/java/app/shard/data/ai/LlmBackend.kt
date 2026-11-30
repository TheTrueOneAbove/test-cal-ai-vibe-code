package app.shard.data.ai

/** A tool call the model asked for. [argumentsJson] is null when the model's input couldn't be read. */
data class ToolCall(val id: String, val name: String, val argumentsJson: String?)

data class ToolResult(val callId: String, val content: String, val isError: Boolean)

enum class StopKind { EndTurn, ToolUse, MaxTokens, Refusal }

data class StepResult(val stop: StopKind, val toolCalls: List<ToolCall>, val refusalMessage: String? = null)

/** An error from the AI provider, already worded for people. */
class AiException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * One provider-specific conversation. The engine drives the tool loop; a backend only knows how
 * to stream one model call over its own (provider-native) history.
 */
interface LlmBackend {
    fun addUserMessage(text: String)

    /** All results for one assistant turn go back together, in one message where the API allows. */
    fun addToolResults(results: List<ToolResult>)

    /** Streams one model response, appending it to the history. [onText] receives text as it arrives. */
    suspend fun step(onText: (String) -> Unit): StepResult

    /** Opaque copy of the history, used to roll back a turn that failed or was stopped. */
    fun snapshot(): Any

    fun restore(snapshot: Any)

    suspend fun listModels(): List<AiModel>

    /** Releases network resources. */
    fun close() {}
}
