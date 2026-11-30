package app.shard.ui.ai

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.shard.data.ProjectPreview
import app.shard.data.ai.AiConfig
import app.shard.data.ai.AiException
import app.shard.data.ai.AiModel
import app.shard.data.ai.AiProtocol
import app.shard.data.ai.AiSettingsStore
import app.shard.data.ai.AiToolbox
import app.shard.data.ai.AnthropicBackend
import app.shard.data.ai.GeminiBackend
import app.shard.data.ai.LlmBackend
import app.shard.data.ai.OpenAiCompatBackend
import app.shard.data.ai.ShardAiPrompt
import app.shard.data.ai.ShardAiSession
import app.shard.data.ai.ToolCall
import app.shard.data.ai.ToolOutcome
import app.shard.data.ai.TurnSink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient

enum class MessageState { Streaming, Done, Stopped, Failed }

@Immutable
data class ToolActivity(val id: String, val label: String, val running: Boolean, val failed: Boolean = false)

@Immutable
data class ChatMessage(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val activities: List<ToolActivity> = emptyList(),
    val projects: List<ProjectPreview> = emptyList(),
    val state: MessageState = MessageState.Done,
    /** Refusals, truncation and errors, shown under the reply. */
    val note: String? = null,
)

/** Activity-scoped so the conversation survives leaving and reopening Shard AI. */
class AiViewModel(
    private val settings: AiSettingsStore,
    private val toolbox: AiToolbox,
    private val http: OkHttpClient,
    private val json: Json,
    private val curseForgeConnected: () -> Boolean,
) : ViewModel() {

    val config: StateFlow<AiConfig?> = settings.config

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    /** The project the user opened Shard AI from, if any. */
    private val _context = MutableStateFlow<ProjectPreview?>(null)
    val context: StateFlow<ProjectPreview?> = _context.asStateFlow()

    private var session: ShardAiSession? = null
    private var sessionConfig: AiConfig? = null
    private var job: Job? = null
    private var ids = 0L

    init {
        // A different provider, key or model starts a fresh conversation.
        viewModelScope.launch {
            config.collect { cfg ->
                if (sessionConfig != null && cfg != sessionConfig) newChat()
            }
        }
    }

    fun setContext(project: ProjectPreview?) {
        _context.value = project
    }

    fun send(text: String) {
        val cfg = config.value ?: return
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _running.value) return
        _running.value = true
        val reply = ChatMessage(++ids, fromUser = false, text = "", state = MessageState.Streaming)
        _messages.update { it + ChatMessage(++ids, fromUser = true, text = trimmed) + reply }
        val project = _context.value
        val prompt = if (project != null) {
            "[The user is viewing the ${project.source.label} project “${project.title}” (source ${project.source.id}, id ${project.id}).]\n\n$trimmed"
        } else {
            trimmed
        }

        job = viewModelScope.launch {
            val buffer = StringBuilder()
            val lock = Any()
            fun flush() {
                val pending = synchronized(lock) {
                    if (buffer.isEmpty()) return
                    buffer.toString().also { buffer.clear() }
                }
                update(reply.id) { it.copy(text = it.text + pending) }
            }
            // Batch streamed text into ~20 UI updates per second instead of one per token.
            val flusher = launch {
                while (isActive) {
                    delay(50)
                    flush()
                }
            }
            val sink = object : TurnSink {
                override fun text(delta: String) {
                    synchronized(lock) { buffer.append(delta) }
                }

                override fun toolStarted(call: ToolCall) {
                    flush()
                    update(reply.id) { it.copy(activities = it.activities + ToolActivity(call.id, startLabel(call.name), running = true)) }
                }

                override fun toolFinished(call: ToolCall, outcome: ToolOutcome) {
                    update(reply.id) { msg ->
                        val known = msg.activities.any { it.id == call.id }
                        val done = ToolActivity(call.id, outcome.label, running = false, failed = outcome.isError)
                        msg.copy(
                            activities = if (known) msg.activities.map { if (it.id == call.id) done else it } else msg.activities + done,
                            projects = (msg.projects + outcome.projects).distinctBy { it.key }.take(MAX_CARDS),
                        )
                    }
                }

                override fun refusal(message: String) {
                    update(reply.id) { it.copy(note = message) }
                }

                override fun truncated() {
                    update(reply.id) { it.copy(note = "The reply was cut short. Try asking a narrower question.") }
                }
            }
            try {
                sessionFor(cfg).runTurn(prompt, sink)
                flush()
                update(reply.id) { it.copy(state = MessageState.Done) }
            } catch (e: CancellationException) {
                flush()
                update(reply.id) { it.copy(state = MessageState.Stopped, activities = it.activities.map { a -> a.copy(running = false) }) }
                throw e
            } catch (e: AiException) {
                flush()
                update(reply.id) { it.copy(state = MessageState.Failed, note = e.message, activities = it.activities.map { a -> a.copy(running = false) }) }
            } catch (e: Throwable) {
                flush()
                update(reply.id) {
                    it.copy(state = MessageState.Failed, note = "Something went wrong: ${e.message ?: e::class.java.simpleName}", activities = it.activities.map { a -> a.copy(running = false) })
                }
            } finally {
                flusher.cancel()
                _running.value = false
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    fun newChat() {
        job?.cancel()
        session?.close()
        session = null
        sessionConfig = null
        _messages.value = emptyList()
    }

    /** Lists the models a key can use; also proves the key works. Never throws, except to cancel. */
    suspend fun fetchModels(draft: AiConfig): Result<List<AiModel>> = try {
        // Setting up a client takes a moment (the Claude SDK prepares its JSON handling), so it
        // happens off the main thread, like everything else here.
        val models = withContext(Dispatchers.Default) {
            val backend = backendFor(draft, systemPrompt = "")
            try {
                backend.listModels()
            } finally {
                backend.close()
            }
        }
        Result.success(models)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e as? AiException ?: AiException("Couldn't load models: ${e.message ?: e::class.java.simpleName}", e))
    }

    fun save(config: AiConfig) {
        viewModelScope.launch { settings.save(config) }
    }

    fun disconnect() {
        newChat()
        viewModelScope.launch { settings.clear() }
    }

    override fun onCleared() {
        session?.close()
    }

    private suspend fun sessionFor(cfg: AiConfig): ShardAiSession {
        val current = session
        if (current != null && sessionConfig == cfg) return current
        current?.close()
        session = null
        val system = ShardAiPrompt.system(curseForgeConnected())
        val backend = withContext(Dispatchers.Default) { backendFor(cfg, system) }
        return ShardAiSession(backend, toolbox).also {
            session = it
            sessionConfig = cfg
        }
    }

    private fun backendFor(cfg: AiConfig, systemPrompt: String): LlmBackend = when (cfg.provider.protocol) {
        AiProtocol.Anthropic -> AnthropicBackend(cfg, systemPrompt, toolbox.specs)
        AiProtocol.Gemini -> GeminiBackend(cfg, systemPrompt, toolbox.specs, http, json)
        AiProtocol.OpenAiCompatible -> OpenAiCompatBackend(cfg, systemPrompt, toolbox.specs, http, json)
    }

    private fun update(id: Long, transform: (ChatMessage) -> ChatMessage) {
        _messages.update { list -> list.map { if (it.id == id) transform(it) else it } }
    }

    private fun startLabel(tool: String) = when (tool) {
        AiToolbox.SEARCH -> "Searching…"
        AiToolbox.GET_PROJECT -> "Reading project…"
        AiToolbox.GET_VERSIONS -> "Checking versions…"
        else -> "Working…"
    }

    private companion object {
        const val MAX_CARDS = 12
    }
}
