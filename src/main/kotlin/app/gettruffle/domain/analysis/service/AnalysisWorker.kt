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

    // Set when the provider says it is busy or cannot be used; no claims until then.
    @Volatile
    private var pausedUntil: Instant? = null

    // When busy or unavailable answers began with no success since, and which of the two operators were told about.
    @Volatile
    private var troubleSince: Instant? = null

    @Volatile
    private var alertedUnavailable = false

    @Volatile
    private var alertedBusy = false

    // The last busy or unavailable answer; trouble seen again after a long quiet spell (an empty queue) is a new episode.
    @Volatile
    private var lastTroubleAt: Instant? = null

    @Volatile
    private var modelErrorAlertedAt: Instant? = null

    // Announcements whose server errors came with no other answer, and when. Kept for a while even before an outage is
    // declared: a spell that starts busy probes one announcement per run, so two failures only ever meet across runs.
    private val transientFailures = mutableMapOf<UUID, Instant>()

    // Announcements given back in the outage declared in the current spell of trouble; it lasts until a success.
    private val outageAnnouncements = mutableSetOf<UUID>()

    // Attempts used up by model errors since the last alert, so a held-back alert still reports them.
    @Volatile
    private var modelErrorsSinceAlert = 0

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
        // While the provider keeps refusing, one call is enough to notice it is back; the rest would only fill the ledger.
        val size = if (troubleSince != null) 1 else minOf(properties.concurrency, budget)
        val claimed = queue.claim(version, size, properties.lease, properties.maxAttempts)
        val inputs = originals.find(claimed.map { it.announcementId }).associateBy { it.id }
        val results =
            Executors
                .newVirtualThreadPerTaskExecutor()
                .use { executor ->
                    claimed
                        .map { item -> executor.submit<Processed> { process(item, inputs, version, metered) } }
                        .map { it.get() }
                }.let { settleTransient(it) }
        watchProvider(results)
        return AnalysisRun(
            enqueued,
            claimed.size,
            succeeded = results.count { it.status == AnalysisStatus.SUCCEEDED },
            retried = results.count { it.status == AnalysisStatus.PENDING },
            failed = results.count { it.status == AnalysisStatus.FAILED },
            limited = false,
        )
    }

    // Runs after each batch on the scheduler thread. An unusable account is reported at once; busy answers only once
    // they have lasted long enough to be more than a burst (a monthly spend cap also answers 429). Busy answers next to
    // successes are a rate limit at work, not an outage. A success with nothing unusable ends the trouble.
    private fun watchProvider(results: List<Processed>) {
        val now = clock.instant()
        val unavailable = results.firstOrNull { it.reason == AnalysisFailureReason.MODEL_UNAVAILABLE }
        val busy = results.firstOrNull { it.reason == AnalysisFailureReason.MODEL_BUSY || it.outage }
        val succeeded = results.any { it.status == AnalysisStatus.SUCCEEDED }
        when {
            unavailable != null -> {
                val since = troubleStart(now)
                if (!alertedUnavailable) {
                    alertedUnavailable = true
                    alertTrouble(unavailable, since, unavailable = true)
                }
            }

            busy != null && !succeeded -> {
                val since = troubleStart(now)
                if (!alertedBusy && !Duration.between(since, now).minus(BUSY_ALERT_AFTER).isNegative) {
                    alertedBusy = true
                    alertTrouble(busy, since, unavailable = false)
                }
            }

            succeeded -> {
                troubleSince?.let { since -> if (alertedUnavailable || alertedBusy) alertRecovered(since) }
                troubleSince = null
                lastTroubleAt = null
                alertedUnavailable = false
                alertedBusy = false
                transientFailures.clear()
                outageAnnouncements.clear()
            }
        }
        val exhausted =
            results.filter { it.status == AnalysisStatus.FAILED && it.reason == AnalysisFailureReason.MODEL_ERROR }
        if (exhausted.isNotEmpty()) alertModelErrors(exhausted)
    }

    private fun troubleStart(now: Instant): Instant {
        if (lastTroubleAt?.let { Duration.between(it, now) > TROUBLE_GAP } == true) {
            troubleSince = null
            alertedUnavailable = false
            alertedBusy = false
            transientFailures.clear()
            outageAnnouncements.clear()
        }
        lastTroubleAt = now
        return troubleSince ?: now.also { troubleSince = it }
    }

    // Runs on its own virtual thread; the usage ledger and the queue update one row each, so calls do not collide.
    private fun process(
        item: ClaimedAnalysis,
        inputs: Map<UUID, ProfileInput>,
        version: String,
        metered: Boolean,
    ): Processed {
        // A deleted announcement takes its analysis rows with it, so there is nothing left to record.
        val input = inputs[item.announcementId] ?: return Processed(null)
        val countedOn = if (metered) usage.recordCall() else null
        return when (val outcome = call.run(input, version)) {
            is CallOutcome.Succeeded -> {
                if (metered) usage.recordTokens(outcome.response.inputTokens, outcome.response.outputTokens)
                Processed(AnalysisStatus.SUCCEEDED.takeIf { queue.succeed(item, outcome) })
            }

            is CallOutcome.Failed if outcome.reason in GIVEN_BACK -> {
                val pause = if (outcome.reason == AnalysisFailureReason.MODEL_BUSY) BUSY_PAUSE else UNAVAILABLE_PAUSE
                pauseUntil(clock.instant().plus(pause))
                countedOn?.let { usage.forgetCall(it) }
                log.warn("Analysis provider {}, pausing: analysis={} error={}", outcome.reason, item.id, outcome.error)
                val status = AnalysisStatus.PENDING.takeIf { queue.release(item, outcome, pause) }
                Processed(status, outcome.reason, outcome.error)
            }

            // Settled once the whole run is in: an outage and one announcement's trouble look alike from here.
            is CallOutcome.Failed if outcome.transient -> {
                Processed(null, outcome.reason, outcome.error, deferred = item to outcome)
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
                val status = queue.fail(item, outcome, properties.maxAttempts, properties.retryDelay)
                Processed(status, outcome.reason, outcome.error)
            }
        }
    }

    // Server errors or lost connections on every call of a run, with no answer of any other kind, are an outage: the
    // attempts go back and the run pauses like a busy answer, and each row waits long enough that the next one-call
    // probe tries another, so one announcement that always fails cannot hold the queue. Next to any other answer the
    // provider is up, so the failure is that announcement's own and costs an attempt.
    // Busy or unavailable answers say nothing about whether the provider is up for the rest. One announcement failing
    // alone is its own trouble, not an outage: it takes two different announcements failing so within TROUBLE_GAP, in
    // this run or earlier ones with no success between, so a single announcement that always fails uses up its
    // attempts instead of being probed forever. The first of the two may already have spent an attempt.
    private fun settleTransient(results: List<Processed>): List<Processed> {
        if (results.none { it.deferred != null }) return results
        val now = clock.instant()
        transientFailures.entries.removeIf { Duration.between(it.value, now) > TROUBLE_GAP }
        val failedHere = results.mapNotNull { it.deferred?.first?.announcementId }.toSet()
        val answered =
            results.any {
                it.status == AnalysisStatus.SUCCEEDED ||
                    (it.reason != null && it.deferred == null && it.reason !in GIVEN_BACK)
            }
        if (!answered) failedHere.forEach { transientFailures[it] = now }
        // Once declared, the outage holds until a success, even when the probes keep landing on one announcement.
        val outage =
            !answered && (outageAnnouncements.isNotEmpty() || transientFailures.size >= OUTAGE_MIN_ANNOUNCEMENTS)
        if (outage) outageAnnouncements += failedHere
        return results.map { processed ->
            val (item, outcome) = processed.deferred ?: return@map processed
            if (outage) {
                pauseUntil(clock.instant().plus(BUSY_PAUSE))
                log.warn("Analysis provider unreachable, pausing: analysis={} error={}", item.id, outcome.error)
                val given = outcome.copy(reason = AnalysisFailureReason.MODEL_OUTAGE)
                val status = AnalysisStatus.PENDING.takeIf { queue.release(item, given, OUTAGE_ROW_DELAY) }
                Processed(status, AnalysisFailureReason.MODEL_OUTAGE, outcome.error, outage = true)
            } else {
                log.warn(
                    "Analysis attempt failed: analysis={} announcement={} attempt={} reason={} error={}",
                    item.id,
                    item.announcementId,
                    item.attempts,
                    outcome.reason,
                    outcome.error,
                )
                // While in trouble the next one-call probe must pick another announcement, or two failures never meet.
                val delay =
                    if (troubleSince !=
                        null
                    ) {
                        maxOf(properties.retryDelay, OUTAGE_ROW_DELAY)
                    } else {
                        properties.retryDelay
                    }
                val status = queue.fail(item, outcome, properties.maxAttempts, delay)
                Processed(status, outcome.reason, outcome.error)
            }
        }
    }

    // Calls finish side by side; the longer pause wins, so a busy answer cannot shorten an unavailable one.
    @Synchronized
    private fun pauseUntil(until: Instant) {
        if (pausedUntil?.isAfter(until) != true) pausedUntil = until
    }

    private fun alertTrouble(
        trouble: Processed,
        since: Instant,
        unavailable: Boolean,
    ) {
        val (subject, result, check) =
            if (unavailable) {
                Triple(
                    "분석 모델을 쓸 수 없음",
                    "인증·결제·권한·모델 오류 (시도 횟수는 쓰지 않고 ${UNAVAILABLE_PAUSE.toMinutes()}분마다 다시 시도)",
                    "API 키(ANTHROPIC_API_KEY), 크레딧·결제, 모델 이름(app.analysis.model.anthropic.model)",
                )
            } else {
                Triple(
                    "분석 호출이 ${BUSY_ALERT_AFTER.toMinutes()}분 넘게 막힘",
                    "요청 한도·과부하·서버 오류·연결 실패가 계속됨 (시도 횟수는 쓰지 않고 ${BUSY_PAUSE.toMinutes()}분마다 다시 시도)",
                    "월 지출 한도·요청 한도(Console), 제공자 장애 공지, 서버의 외부 연결",
                )
            }
        adminMail.send(
            subject,
            """
            단계: 분석
            결과: $result
            오류: ${trouble.error}
            확인: $check
            시작: $since
            시각: ${clock.instant()}
            다시 성공하면 한 번 더 알립니다.
            """.trimIndent(),
        )
    }

    private fun alertRecovered(since: Instant) {
        adminMail.send(
            "분석 호출 복구",
            """
            단계: 분석
            결과: 모델 호출이 다시 성공함 (미뤄 둔 공고는 이어서 분석)
            막힌 동안: $since ~ ${clock.instant()}
            """.trimIndent(),
        )
    }

    // A server error or timeout next to other answers costs the announcement its attempts; once they are gone nothing
    // retries it, so operators hear of it, at most once an hour.
    private fun alertModelErrors(exhausted: List<Processed>) {
        val now = clock.instant()
        modelErrorsSinceAlert += exhausted.size
        if (modelErrorAlertedAt?.plus(MODEL_ERROR_ALERT_EVERY)?.isAfter(now) == true) return
        modelErrorAlertedAt = now
        val count = modelErrorsSinceAlert
        modelErrorsSinceAlert = 0
        adminMail.send(
            "분석 실패: 모델 호출 오류",
            """
            단계: 분석
            결과: ${count}건이 모델 호출 오류로 시도 횟수를 다 써 실패로 끝남 (지난 알림 뒤 합계, 자동으로 다시 시도하지 않음)
            오류: ${exhausted.first().error}
            확인: 제공자 장애 공지, announcement_analysis의 status = 'FAILED' and failure_reason = 'MODEL_ERROR'
            시각: $now
            같은 알림은 ${MODEL_ERROR_ALERT_EVERY.toMinutes()}분 동안 다시 보내지 않습니다.
            """.trimIndent(),
        )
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

    // What one claimed call ended as; reason and error only for a failure. Deferred holds a transient failure until the
    // run is in; outage marks one given back because the whole run failed so.
    private data class Processed(
        val status: AnalysisStatus?,
        val reason: AnalysisFailureReason? = null,
        val error: String? = null,
        val deferred: Pair<ClaimedAnalysis, CallOutcome.Failed>? = null,
        val outage: Boolean = false,
    )

    private companion object {
        // The client already waited as the API asked; a minute lets a rate-limit window pass.
        val BUSY_PAUSE: Duration = Duration.ofMinutes(1)

        // Nothing fixes a revoked key or an empty balance by itself; a probe every ten minutes notices the fix.
        val UNAVAILABLE_PAUSE: Duration = Duration.ofMinutes(10)
        val BUSY_ALERT_AFTER: Duration = Duration.ofMinutes(30)

        // Longer than any pause between probes, so only a spell with no claims at all ends an episode this way.
        val TROUBLE_GAP: Duration = Duration.ofMinutes(30)

        // Longer than the run's pause, so the next probe after an outage run picks a different announcement.
        val OUTAGE_ROW_DELAY: Duration = Duration.ofMinutes(10)
        const val OUTAGE_MIN_ANNOUNCEMENTS = 2
        val MODEL_ERROR_ALERT_EVERY: Duration = Duration.ofHours(1)
        val GIVEN_BACK = setOf(AnalysisFailureReason.MODEL_BUSY, AnalysisFailureReason.MODEL_UNAVAILABLE)
    }
}
