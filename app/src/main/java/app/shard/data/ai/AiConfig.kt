package app.shard.data.ai

import androidx.compose.runtime.Immutable
import app.shard.data.SecretStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class AiProtocol { Anthropic, Gemini, OpenAiCompatible }

/** Supported providers. Claude and Gemini use their own APIs; the rest speak OpenAI Chat Completions. */
enum class AiProvider(
    val label: String,
    val protocol: AiProtocol,
    val defaultBaseUrl: String,
    /** Where users create a key. */
    val keysUrl: String,
    val keyHint: String,
) {
    Anthropic("Anthropic (Claude)", AiProtocol.Anthropic, "https://api.anthropic.com", "https://console.anthropic.com/settings/keys", "sk-ant-…"),
    Gemini("Google Gemini", AiProtocol.Gemini, "https://generativelanguage.googleapis.com/v1beta", "https://aistudio.google.com/apikey", "AIza…"),
    OpenAI("OpenAI", AiProtocol.OpenAiCompatible, "https://api.openai.com/v1", "https://platform.openai.com/api-keys", "sk-…"),
    OpenRouter("OpenRouter", AiProtocol.OpenAiCompatible, "https://openrouter.ai/api/v1", "https://openrouter.ai/keys", "sk-or-…"),
    Groq("Groq", AiProtocol.OpenAiCompatible, "https://api.groq.com/openai/v1", "https://console.groq.com/keys", "gsk_…"),
    XAI("xAI", AiProtocol.OpenAiCompatible, "https://api.x.ai/v1", "https://console.x.ai", "xai-…"),
    Mistral("Mistral", AiProtocol.OpenAiCompatible, "https://api.mistral.ai/v1", "https://console.mistral.ai/api-keys", "API key"),
    DeepSeek("DeepSeek", AiProtocol.OpenAiCompatible, "https://api.deepseek.com/v1", "https://platform.deepseek.com/api_keys", "sk-…"),
    Custom("Other (OpenAI-compatible)", AiProtocol.OpenAiCompatible, "", "", "API key");

    /** Model to preselect before the list is loaded; null means "pick from the provider's list". */
    val defaultModel: String?
        get() = when (this) {
            Anthropic -> ClaudeModels.DEFAULT
            else -> null
        }

    /** The model to select once the provider's list is known; null leaves the choice to the user. */
    fun suggestModel(models: List<AiModel>): String? = when (this) {
        Anthropic -> ClaudeModels.DEFAULT.takeIf { d -> models.any { it.id == d } } ?: models.firstOrNull()?.id
        Gemini -> GeminiModels.suggest(models)
        else -> models.singleOrNull()?.id
    }

    companion object {
        /** Best guess from a key's prefix; null when the key doesn't reveal its provider. */
        fun detect(key: String): AiProvider? {
            val k = key.trim()
            return when {
                k.startsWith("sk-ant-") -> Anthropic
                k.startsWith("sk-or-") -> OpenRouter
                k.startsWith("AIza") -> Gemini
                k.startsWith("gsk_") -> Groq
                k.startsWith("xai-") -> XAI
                k.startsWith("sk-") -> OpenAI
                else -> null
            }
        }
    }
}

@Immutable
@Serializable
data class AiConfig(
    val provider: AiProvider,
    val apiKey: String,
    val model: String,
    /** Only used by [AiProvider.Custom]; other providers use their default endpoint. */
    val baseUrl: String = "",
) {
    val endpoint: String
        get() = (if (provider == AiProvider.Custom) baseUrl else provider.defaultBaseUrl).trim().trimEnd('/')
}

@Immutable
data class AiModel(val id: String, val displayName: String)

/** Request settings per Claude model generation (see the Claude API model table). */
object ClaudeModels {
    const val DEFAULT = "claude-opus-5-5"

    private val CURRENT = Regex("""^claude-(opus-(5|5-5|4-6|4-7|4-8)|sonnet-(5|5-5|4-6)|haiku-5-5|fable-5(-1|-2)?|mythos-5(-1|-2)?)$""")
    private val WITH_SERVER_FALLBACKS = setOf("claude-opus-5-5", "claude-opus-5", "claude-sonnet-5-5", "claude-fable-5-1", "claude-fable-5-2")

    /** Adaptive thinking and the effort parameter. Older models reject both. */
    fun isCurrent(model: String) = CURRENT.matches(model)

    /** Server-side refusal fallbacks (beta). */
    fun supportsFallbacks(model: String) = model in WITH_SERVER_FALLBACKS

    fun maxTokens(model: String): Long = if (isCurrent(model)) 64_000L else 8_192L
}

/** Persists the AI provider settings, encrypted with the API key inside. */
class AiSettingsStore(private val secrets: SecretStore, private val json: Json, scope: CoroutineScope) {

    val config: StateFlow<AiConfig?> = secrets.observe(KEY)
        .map { raw -> raw?.let { runCatching { json.decodeFromString(AiConfig.serializer(), it) }.getOrNull() } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    suspend fun save(config: AiConfig) = secrets.put(KEY, json.encodeToString(AiConfig.serializer(), config))

    suspend fun clear() = secrets.put(KEY, null)

    private companion object {
        const val KEY = "ai_config"
    }
}
