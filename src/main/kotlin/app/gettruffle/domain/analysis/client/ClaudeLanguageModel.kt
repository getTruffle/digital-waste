package app.gettruffle.domain.analysis.client

import app.gettruffle.domain.analysis.config.AnalysisProperties
import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.core.LogLevel
import com.anthropic.errors.AnthropicException
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicRetryableException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.models.messages.CacheControlEphemeral
import com.anthropic.models.messages.JsonOutputFormat
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.TextBlockParam
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.ConcurrentHashMap

// Claude through the official SDK. A request carries the analysis prompt and one announcement's public text, nothing
// about members. The output schema goes through structured outputs minus the constraints the API does not accept;
// AnalysisOutputs checks those ranges and lengths on the way back. Tests pass a client aimed at a local server.
@Component
@ConditionalOnProperty(name = ["app.analysis.model.provider"], havingValue = ClaudeLanguageModel.PROVIDER)
class ClaudeLanguageModel(
    properties: AnalysisProperties,
    private val json: JsonMapper,
    private val client: AnthropicClient = client(properties.model.anthropic),
) : LanguageModel {
    private val settings = properties.model.anthropic
    private val schemas = ConcurrentHashMap<String, JsonOutputFormat.Schema>()

    override fun complete(request: ModelRequest): ModelResponse {
        val message =
            try {
                client.messages().create(params(request))
            } catch (failure: AnthropicServiceException) {
                val status = failure.statusCode()
                throw LanguageModelException(
                    "Claude answered $status",
                    failure,
                    busy = status in BUSY_STATUSES,
                    unavailable = status in UNAVAILABLE_STATUSES,
                    transient = status == REQUEST_TIMEOUT || (status >= SERVER_ERROR && status !in BUSY_STATUSES),
                )
            } catch (failure: AnthropicException) {
                throw LanguageModelException(
                    "Claude call failed: ${failure.javaClass.simpleName}",
                    failure,
                    transient = failure is AnthropicIoException || failure is AnthropicRetryableException,
                )
            }
        // A cut-off or refused answer may not match the schema. It comes back unfinished rather than as an exception,
        // so the call that was billed is still counted before it is retried.
        val stop = message.stopReason().orElse(null)
        val usage = message.usage()
        val cached = usage.cacheCreationInputTokens().orElse(0) + usage.cacheReadInputTokens().orElse(0)
        return ModelResponse(
            text =
                message
                    .content()
                    .mapNotNull { block ->
                        block.text().map { it.text() }.orElse(null)
                    }.joinToString(""),
            model = message.model().asString(),
            // Cached prompt tokens are input too, so the daily token cap sees the whole request.
            inputTokens = (usage.inputTokens() + cached).toInt(),
            outputTokens = usage.outputTokens().toInt(),
            finished = stop == StopReason.END_TURN,
            stopReason = stop?.toString(),
        )
    }

    // The system prompt is the same for every announcement, so it is cached and later calls read it at a discount.
    internal fun params(request: ModelRequest): MessageCreateParams {
        val format = JsonOutputFormat.builder().schema(schema(request.outputSchema)).build()
        val output = OutputConfig.builder().format(format)
        settings.effort?.let { output.effort(OutputConfig.Effort.of(it)) }
        val system = TextBlockParam.builder().text(request.system).cacheControl(CacheControlEphemeral.builder().build())
        return MessageCreateParams
            .builder()
            .model(settings.model)
            .maxTokens(request.maxOutputTokens.toLong())
            .systemOfTextBlockParams(listOf(system.build()))
            .addUserMessage(request.input)
            .outputConfig(output.build())
            .build()
    }

    private fun schema(source: String): JsonOutputFormat.Schema =
        schemas.computeIfAbsent(source) {
            val supported = supported(json.readValue(source, MAP)) as Map<*, *>
            JsonOutputFormat.Schema
                .builder()
                .putAllAdditionalProperties(
                    supported.entries.associate { (key, value) ->
                        key.toString() to
                            JsonValue.from(value)
                    },
                ).build()
        }

    // Drops keywords structured outputs rejects. Keys of a "properties" object are field names, not keywords, so a
    // field that happened to be called "pattern" would survive.
    private fun supported(node: Any?): Any? =
        when (node) {
            is Map<*, *> -> {
                node.entries
                    .filterNot { (key, _) -> key in UNSUPPORTED }
                    .associate { (key, value) ->
                        key.toString() to
                            if (key == PROPERTIES && value is Map<*, *>) {
                                value.entries.associate { (name, field) -> name.toString() to supported(field) }
                            } else {
                                supported(value)
                            }
                    }
            }

            is List<*> -> {
                node.map(::supported)
            }

            else -> {
                node
            }
        }

    companion object {
        const val PROVIDER = "anthropic"

        // Rate limited, overloaded or briefly unavailable even after the client's own retries.
        private val BUSY_STATUSES = setOf(429, 503, 529)

        // Revoked key, billing problem, no permission, model unknown to the account: every call fails alike.
        private val UNAVAILABLE_STATUSES = setOf(401, 402, 403, 404)
        private const val REQUEST_TIMEOUT = 408
        private const val SERVER_ERROR = 500
        private const val PROPERTIES = "properties"
        private val MAP = object : TypeReference<Map<String, Any?>>() {}
        private val UNSUPPORTED =
            setOf(
                "minimum",
                "maximum",
                "exclusiveMinimum",
                "exclusiveMaximum",
                "multipleOf",
                "minLength",
                "maxLength",
                "minItems",
                "maxItems",
                "uniqueItems",
                "pattern",
            )

        // Logging off regardless of ANTHROPIC_LOG: its debug level writes request and response bodies, and model input
        // and output never go to the log.
        fun client(settings: AnalysisProperties.Anthropic): AnthropicClient =
            AnthropicOkHttpClient
                .builder()
                .apiKey(settings.apiKey)
                .timeout(settings.timeout)
                .maxRetries(settings.maxRetries)
                .logLevel(LogLevel.OFF)
                .build()
    }
}
