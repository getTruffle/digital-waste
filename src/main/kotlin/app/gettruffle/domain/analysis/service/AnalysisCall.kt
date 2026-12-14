package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.LanguageModel
import app.gettruffle.domain.analysis.client.LanguageModelException
import app.gettruffle.domain.analysis.client.ModelRequest
import app.gettruffle.domain.analysis.client.ModelResponse
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalysisFailureReason
import app.gettruffle.domain.analysis.dto.AnalysisFlags
import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.announcement.dto.ProfileInput
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.time.Instant

sealed interface CallOutcome {
    val response: ModelResponse?
    val latencyMs: Int

    data class Succeeded(
        val output: AnalysisOutput,
        val flags: AnalysisFlags,
        override val response: ModelResponse,
        override val latencyMs: Int,
    ) : CallOutcome

    // Transient: a server error or lost connection, which the worker weighs against the rest of its run.
    data class Failed(
        val reason: AnalysisFailureReason,
        val error: String,
        override val response: ModelResponse?,
        override val latencyMs: Int,
        val transient: Boolean = false,
    ) : CallOutcome
}

// One model call for one announcement: build the input, call outside any transaction, then validate and check
// evidence. Nothing here writes to the database.
@Component
class AnalysisCall(
    private val model: LanguageModel,
    private val prompts: AnalysisPrompts,
    private val properties: AnalysisProperties,
    private val json: JsonMapper,
    private val clock: Clock,
) {
    fun run(
        input: ProfileInput,
        promptVersion: String,
    ): CallOutcome {
        val prompt = prompts.get(promptVersion)
        val built = AnalysisInputs.build(input, properties.maxInputChars, json)
        val started = clock.instant()
        val response =
            try {
                model.complete(ModelRequest(prompt.system, built.text, prompt.schema, properties.maxOutputTokens))
            } catch (e: RuntimeException) {
                // Our own model-error messages carry only a status or exception name, never request text.
                val model = e as? LanguageModelException
                val error = model?.message ?: e.javaClass.simpleName
                val reason =
                    when {
                        model?.busy == true -> AnalysisFailureReason.MODEL_BUSY
                        model?.unavailable == true -> AnalysisFailureReason.MODEL_UNAVAILABLE
                        else -> AnalysisFailureReason.MODEL_ERROR
                    }
                return CallOutcome.Failed(reason, error, null, since(started), transient = model?.transient == true)
            }
        val latency = since(started)
        if (!response.finished) {
            return CallOutcome.Failed(
                AnalysisFailureReason.INVALID_OUTPUT,
                "answer stopped early: ${response.stopReason}",
                response,
                latency,
            )
        }
        val output =
            try {
                AnalysisOutputs.parse(response.text, json, prompt.schemaVersion)
            } catch (e: InvalidAnalysisOutput) {
                return CallOutcome.Failed(AnalysisFailureReason.INVALID_OUTPUT, e.problem, response, latency)
            }
        val checked = EvidenceCheck.apply(output, built.evidenceSource)
        val summary =
            SummaryCheck.apply(
                checked.output.summary,
                checked.output.attributes.newLoan,
                built.evidenceSource,
            )
        val others = SummaryCheck.others(checked.output.conditions.others, built.evidenceSource)
        val deadline = summary.summary.deadline
        // An event-end deadline stands in for a missing registration deadline, so a different stated date is expected.
        val eventBased = input.sourceHints[DEADLINE_BASIS] == EVENT_END
        val flags =
            AnalysisFlags(
                truncated = built.truncated,
                evidenceFailures = checked.failures,
                evidenceCheckVersion = EvidenceCheck.VERSION,
                summaryFailures = summary.failures + others.failures,
                deadlineMismatch =
                    !eventBased && deadline != null && input.applyEndDate != null && deadline != input.applyEndDate,
            )
        val conditions = checked.output.conditions.copy(others = AnalysisOutputs.shorten(others.others))
        return CallOutcome.Succeeded(
            checked.output.copy(summary = summary.summary, conditions = conditions),
            flags,
            response,
            latency,
        )
    }

    private companion object {
        const val DEADLINE_BASIS = "deadlineBasis"
        const val EVENT_END = "eventEnd"
    }

    private fun since(started: Instant) =
        Duration
            .between(started, clock.instant())
            .toMillis()
            .coerceIn(0, Int.MAX_VALUE.toLong())
            .toInt()
}
