package app.shard.data.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.atomic.AtomicBoolean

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

    /** Releases network resources. Never blocks, so it is safe to call on the main thread. */
    fun close() {}
}

/**
 * Closing an HTTP client or stream can touch sockets (a TLS connection sends a close message), and
 * Android throws `NetworkOnMainThreadException` for that on the main thread. So it always happens
 * on a background thread, and failures while closing are ignored.
 */
internal fun closeInBackground(close: () -> Unit) {
    Dispatchers.IO.asExecutor().execute { runCatching(close) }
}

/**
 * Runs blocking network I/O on a background thread. Cancelling the caller returns at once and
 * calls [onCancel] (on a background thread) to unblock the work, e.g. by closing its stream; the
 * work sees `isCancelled() == true` from then on. Errors of any kind reach the caller.
 */
internal suspend fun <T> blockingIo(onCancel: () -> Unit = {}, work: (isCancelled: () -> Boolean) -> T): T =
    suspendCancellableCoroutine { continuation ->
        val cancelled = AtomicBoolean(false)
        continuation.invokeOnCancellation {
            cancelled.set(true)
            closeInBackground(onCancel)
        }
        Dispatchers.IO.asExecutor().execute {
            val result = runCatching { work { cancelled.get() } }
            if (!cancelled.get()) continuation.resumeWith(result)
        }
    }
