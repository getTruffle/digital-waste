package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalysisFailureReason
import app.gettruffle.domain.analysis.dto.AnalysisRun
import app.gettruffle.domain.analysis.dto.AnalysisStatus
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.service.AnnouncementOriginals
import app.gettruffle.global.common.time.todayInSeoul
import app.gettruffle.global.mail.AdminMail
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.Executors

// Enqueue, claim within the daily budget, call the model outside any transaction, record the outcome. New
// announcements, changed content and a raised prompt version all reach the model through this one path. The claimed
// calls run side by side, so a run takes as long as its slowest call rather than the sum of them.
@Service
class AnalysisWorker(
    private val queue: AnalysisQueue,
    private val usage: AnalysisUsageLedger,
    private val originals: AnnouncementOriginals,
    private val call: AnalysisCall,
    private val properties: AnalysisProperties,
    private val adminMail: AdminMail,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Volatile
    private var limitAlertedOn: LocalDate? = null

    // Set when the provider says it is busy; no claims until then.
    @Volatile
    private var pausedUntil: Instant? = null

    fun runOnce(): AnalysisRun {
        val version = properties.promptVersion
        // The stub costs nothing, so it is neither metered nor capped; a real provider starts with a full day's budget.
        val metered = properties.model.provider != StubLanguageModel.PROVIDER
        if (metered) queue.requeueStub(version)
        val enqueued = queue.enqueue(version)
        if (pausedUntil?.isAfter(clock.instant()) == true) {
            return AnalysisRun(enqueued, claimed = 0, succeeded = 0, retried = 0, failed = 0, limited = false)
        }
        pausedUntil = null
        val budget =
            if (metered) usage.remainingCalls(properties.dailyCalls, properties.dailyTokens) else properties.concurrency
        if (budget <= 0) {
            alertLimit()
            return AnalysisRun(enqueued, claimed = 0, succeeded = 0, retried = 0, failed = 0, limited = true)
        }
        val claimed =
            queue.claim(
                version,
                minOf(properties.concurrency, budget),
                properties.lease,
                properties.maxAttempts,
            )
        val inputs = originals.find(claimed.map { it.announcementId }).associateBy { it.id }
        val results =
            Executors.newVirtualThreadPerTaskExecutor().use { executor ->
                claimed
                    .map { item -> executor.submit<AnalysisStatus?> { process(item, inputs, version, metered) } }
                    .map { it.get() }
            }
        return AnalysisRun(
            enqueued,
            claimed.size,
            succeeded = results.count { it == AnalysisStatus.SUCCEEDED },
            retried = results.count { it == AnalysisStatus.PENDING },
            failed = results.count { it == AnalysisStatus.FAILED },
            limited = false,
        )
    }

    // Runs on its own virtual thread; the usage ledger and the queue update one row each, so calls do not collide.
    private fun process(
        item: ClaimedAnalysis,
        inputs: Map<UUID, ProfileInput>,
        version: String,
        metered: Boolean,
    ): AnalysisStatus? {
        // A deleted announcement takes its analysis rows with it, so there is nothing left to record.
        val input = inputs[item.announcementId] ?: return null
        if (metered) usage.recordCall()
        return when (val outcome = call.run(input, version)) {
            is CallOutcome.Succeeded -> {
                if (metered) usage.recordTokens(outcome.response.inputTokens, outcome.response.outputTokens)
                AnalysisStatus.SUCCEEDED.takeIf { queue.succeed(item, outcome) }
            }

            is CallOutcome.Failed if outcome.reason == AnalysisFailureReason.MODEL_BUSY -> {
                pausedUntil = clock.instant().plus(BUSY_PAUSE)
                log.warn("Analysis provider busy, pausing: analysis={} error={}", item.id, outcome.error)
                AnalysisStatus.PENDING.takeIf { queue.release(item, outcome, BUSY_PAUSE) }
            }

            is CallOutcome.Failed -> {
                outcome.response?.takeIf { metered }?.let { usage.recordTokens(it.inputTokens, it.outputTokens) }
                log.warn(
                    "Analysis attempt failed: analysis={} announcement={} attempt={} reason={} error={}",
                    item.id,
                    item.announcementId,
                    item.attempts,
                    outcome.reason,
                    outcome.error,
                )
                queue.fail(item, outcome, properties.maxAttempts, properties.retryDelay)
            }
        }
    }

    // Once per Seoul day; the queue simply waits for tomorrow's budget. OpsAlerts takes this over in M5.
    private fun alertLimit() {
        val today = clock.todayInSeoul()
        if (limitAlertedOn == today) return
        limitAlertedOn = today
        val spent = usage.today()
        adminMail.send(
            "분석 일일 상한 도달",
            """
            단계: 분석
            결과: 일일 상한 도달 (남은 공고는 다음 날 이어서 분석)
            호출: ${spent?.calls ?: 0} / ${properties.dailyCalls}
            토큰: ${(spent?.inputTokens ?: 0).toLong() + (spent?.outputTokens ?: 0)} / ${properties.dailyTokens}
            설정: app.analysis.daily-calls, app.analysis.daily-tokens
            시각: ${clock.instant()}
            """.trimIndent(),
        )
    }

    private companion object {
        // The client already waited as the API asked; a minute lets a rate-limit window pass.
        val BUSY_PAUSE: Duration = Duration.ofMinutes(1)
    }
}
