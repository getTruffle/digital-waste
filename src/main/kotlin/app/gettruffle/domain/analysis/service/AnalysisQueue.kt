package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.dto.AnalysisStatus
import app.gettruffle.domain.analysis.repository.AnnouncementAnalysisRepository
import app.gettruffle.global.common.time.todayInSeoul
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Duration
import java.util.UUID

data class ClaimedAnalysis(
    val id: UUID,
    val announcementId: UUID,
    val attempts: Int,
)

// Short transactions around the queue table; the model is always called between them, never inside one.
@Service
class AnalysisQueue(
    private val analyses: AnnouncementAnalysisRepository,
    private val json: JsonMapper,
    private val clock: Clock,
) {
    @Transactional
    fun enqueue(promptVersion: String): Int =
        analyses.enqueue(
            promptVersion,
            json.writeValueAsString(document(emptyMap())),
            clock.todayInSeoul(),
            clock.instant(),
        )

    @Transactional
    fun requeueStub(promptVersion: String): Int {
        analyses.deleteOtherStubVersions(StubLanguageModel.MODEL, promptVersion)
        return analyses.requeueStub(StubLanguageModel.MODEL, promptVersion, clock.instant())
    }

    @Transactional
    fun claim(
        promptVersion: String,
        limit: Int,
        lease: Duration,
        maxAttempts: Int,
    ): List<ClaimedAnalysis> {
        val now = clock.instant()
        analyses.expireExhausted(maxAttempts, now)
        val ids = analyses.claim(promptVersion, limit, maxAttempts, clock.todayInSeoul(), now, now.plus(lease))
        return analyses.findAllById(ids).map { ClaimedAnalysis(it.id, it.announcementId, it.attempts) }
    }

    // False when the lease was lost and another run took the row meanwhile.
    @Transactional
    fun succeed(
        claimed: ClaimedAnalysis,
        outcome: CallOutcome.Succeeded,
    ): Boolean {
        val summary = outcome.output.summary
        val attributes = outcome.output.attributes
        return analyses.succeed(
            id = claimed.id,
            attempts = claimed.attempts,
            summary =
                json.writeValueAsString(
                    document(
                        mapOf(
                            "target" to summary.target,
                            "benefit" to summary.benefit,
                            "deadline" to summary.deadline?.toString(),
                            "documents" to summary.documents,
                            "newLoan" to attributes.newLoan,
                            "newLoanEvidence" to attributes.newLoanEvidence,
                            "applicantType" to attributes.applicantType.json(),
                            "applicable" to attributes.applicable,
                        ),
                        SUMMARY_SCHEMA_VERSION,
                    ),
                ),
            conditions = json.writeValueAsString(outcome.output.conditions),
            flags = json.writeValueAsString(document(json.convertValue(outcome.flags, MAP))),
            model = outcome.response.model,
            inputTokens = outcome.response.inputTokens,
            outputTokens = outcome.response.outputTokens,
            latencyMs = outcome.latencyMs,
            now = clock.instant(),
        ) == 1
    }

    // A busy provider: back to the queue as it was, retried after the pause.
    @Transactional
    fun release(
        claimed: ClaimedAnalysis,
        outcome: CallOutcome.Failed,
        pause: Duration,
    ): Boolean {
        val now = clock.instant()
        return analyses.release(
            claimed.id,
            claimed.attempts,
            outcome.reason.name,
            outcome.error.take(ERROR_CHARS),
            now.plus(pause),
            now,
        ) == 1
    }

    // Retries with a doubling delay until the last attempt, then gives up; null when the lease was lost.
    @Transactional
    fun fail(
        claimed: ClaimedAnalysis,
        outcome: CallOutcome.Failed,
        maxAttempts: Int,
        retryDelay: Duration,
    ): AnalysisStatus? {
        val now = clock.instant()
        val reason = outcome.reason.name
        val error = outcome.error.take(ERROR_CHARS)
        val model = outcome.response?.model
        if (claimed.attempts >= maxAttempts) {
            val updated = analyses.fail(claimed.id, claimed.attempts, reason, error, model, outcome.latencyMs, now)
            return AnalysisStatus.FAILED.takeIf { updated == 1 }
        }
        val retryAt = now.plus(retryDelay.multipliedBy(1L shl (claimed.attempts - 1)))
        val updated =
            analyses.retryLater(
                claimed.id,
                claimed.attempts,
                reason,
                error,
                model,
                outcome.latencyMs,
                retryAt,
                now,
            )
        return AnalysisStatus.PENDING.takeIf { updated == 1 }
    }

    private fun document(
        fields: Map<String, Any?>,
        version: Int = SCHEMA_VERSION,
    ) = linkedMapOf<String, Any?>("schemaVersion" to version) + fields

    private companion object {
        const val SCHEMA_VERSION = 1

        // Version 2 added the new-loan call and the applicant type (prompt v2).
        const val SUMMARY_SCHEMA_VERSION = 2
        const val ERROR_CHARS = 1000
        val MAP = object : TypeReference<Map<String, Any?>>() {}
    }
}
