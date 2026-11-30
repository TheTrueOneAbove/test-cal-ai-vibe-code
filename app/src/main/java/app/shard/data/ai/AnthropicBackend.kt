package app.shard.data.ai

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.http.StreamResponse
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.NotFoundException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.helpers.BetaMessageAccumulator
import com.anthropic.models.beta.messages.BetaContentBlockParam
import com.anthropic.models.beta.messages.BetaMessageParam
import com.anthropic.models.beta.messages.BetaOutputConfig
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent
import com.anthropic.models.beta.messages.BetaStopReason
import com.anthropic.models.beta.messages.BetaThinkingConfigAdaptive
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolResultBlockParam
import com.anthropic.models.beta.messages.MessageCreateParams
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicReference

/** Claude via the official Anthropic Java SDK (beta Messages API, streamed). */
class AnthropicBackend(
    private val config: AiConfig,
    private val systemPrompt: String,
    tools: List<AiToolSpec>,
    clientOverride: AnthropicClient? = null,
) : LlmBackend {

    private val client: AnthropicClient = clientOverride ?: AnthropicOkHttpClient.builder()
        .apiKey(config.apiKey)
        .maxRetries(2)
        .build()

    private val history = mutableListOf<BetaMessageParam>()

    private val betaTools: List<BetaTool> = tools.map { spec ->
        BetaTool.builder()
            .name(spec.name)
            .description(spec.description)
            .inputSchema(
                BetaTool.InputSchema.builder()
                    .properties(
                        BetaTool.InputSchema.Properties.builder().apply {
                            spec.properties.forEach { (name, schema) -> putAdditionalProperty(name, JsonValue.from(schema.toPlain())) }
                        }.build(),
                    )
                    .required(spec.required)
                    .build(),
            )
            // Streams tool input as it is generated; inputs are validated before use (AiToolbox).
            .eagerInputStreaming(true)
            .build()
    }

    override fun addUserMessage(text: String) {
        history += BetaMessageParam.ofUser(text)
    }

    override fun addToolResults(results: List<ToolResult>) {
        if (results.isEmpty()) return
        history += BetaMessageParam.ofUserOfContentBlockParams(
            results.map { r ->
                BetaContentBlockParam.ofToolResult(
                    BetaToolResultBlockParam.builder()
                        .toolUseId(r.callId)
                        .content(r.content)
                        .isError(r.isError)
                        .build(),
                )
            },
        )
    }

    override fun snapshot(): Any = history.toList()

    @Suppress("UNCHECKED_CAST")
    override fun restore(snapshot: Any) {
        history.clear()
        history += snapshot as List<BetaMessageParam>
    }

    private fun buildParams(): MessageCreateParams {
        val model = config.model
        return MessageCreateParams.builder()
            .model(model)
            .maxTokens(ClaudeModels.maxTokens(model))
            .system(systemPrompt)
            .messages(history.toList())
            .apply {
                betaTools.forEach { addTool(it) }
                if (ClaudeModels.isCurrent(model)) {
                    thinking(BetaThinkingConfigAdaptive.builder().build())
                    // Chat answers don't need deep deliberation; low effort keeps replies quick.
                    outputConfig(BetaOutputConfig.builder().effort(BetaOutputConfig.Effort.LOW).build())
                }
                if (ClaudeModels.supportsFallbacks(model)) {
                    // If a request is declined, let the API retry it on a fallback model.
                    addBeta(FALLBACK_BETA)
                    fallbacksDefault()
                }
            }
            .build()
    }

    override suspend fun step(onText: (String) -> Unit): StepResult {
        val params = buildParams()
        val stream = AtomicReference<StreamResponse<BetaRawMessageStreamEvent>?>(null)
        val message = try {
            // Closing the stream is the only way to interrupt a blocking read, so Stop closes it.
            blockingIo(onCancel = { stream.get()?.close() }) { isCancelled ->
                val accumulator = BetaMessageAccumulator.create()
                client.beta().messages().createStreaming(params).use { response ->
                    stream.set(response)
                    if (isCancelled()) return@blockingIo null
                    val events = response.stream().iterator()
                    while (events.hasNext() && !isCancelled()) {
                        val event = events.next()
                        accumulator.accumulate(event)
                        event.contentBlockDelta().ifPresent { delta ->
                            delta.delta().text().ifPresent { if (!isCancelled()) onText(it.text()) }
                        }
                    }
                }
                if (isCancelled()) null else accumulator.message()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw e.toAiException()
        } ?: throw CancellationException("Stopped")

        // Thinking blocks are kept unchanged; the API needs them on the next request.
        history += message.toParam()

        when (message.stopReason().orElse(null)) {
            BetaStopReason.REFUSAL -> {
                val explanation = message.stopDetails().flatMap { it.explanation() }.orElse(null)
                return StepResult(StopKind.Refusal, emptyList(), explanation ?: "Claude declined to answer this request.")
            }
            BetaStopReason.MAX_TOKENS -> return StepResult(StopKind.MaxTokens, emptyList())
            else -> Unit
        }
        val calls = message.content().mapNotNull { block ->
            block.toolUse().orElse(null)?.let { use ->
                // Validated by AiToolbox before use; with eager streaming it may be incomplete.
                val input = runCatching { plainToJson(use._input().convert(Any::class.java)).toString() }.getOrNull()
                ToolCall(id = use.id(), name = use.name(), argumentsJson = input)
            }
        }
        return if (message.stopReason().orElse(null) == BetaStopReason.TOOL_USE && calls.isNotEmpty()) {
            StepResult(StopKind.ToolUse, calls)
        } else {
            StepResult(StopKind.EndTurn, emptyList())
        }
    }

    override suspend fun listModels(): List<AiModel> = try {
        blockingIo {
            client.models().list().autoPager().asSequence().take(100).map { AiModel(it.id(), it.displayName()) }.toList()
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        throw e.toAiException()
    }

    override fun close() = closeInBackground { client.close() }

    private fun Throwable.toAiException(): AiException = when (this) {
        is AiException -> this
        is UnauthorizedException -> AiException("Anthropic rejected the API key.", this)
        is PermissionDeniedException -> AiException("This API key can't use that model.", this)
        is NotFoundException -> AiException("Model “${config.model}” wasn't found. Pick another model in Shard AI settings.", this)
        is RateLimitException -> AiException("Rate limited by Anthropic. Wait a moment and try again.", this)
        is AnthropicServiceException -> AiException("Anthropic returned an error (${statusCode()}). ${message ?: ""}".trim(), this)
        is AnthropicIoException -> AiException("Couldn't reach Anthropic. Check your connection.", this)
        else -> AiException("Something went wrong talking to Anthropic: ${message ?: this::class.java.simpleName}", this)
    }

    private companion object {
        const val FALLBACK_BETA = "server-side-fallback-2026-07-01"
    }
}
