package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.entity.AnalysisUsage
import app.gettruffle.domain.analysis.repository.AnalysisUsageRepository
import app.gettruffle.global.common.time.todayInSeoul
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate

// Daily LLM budget per Seoul day. A call is counted before it is made, so a crash mid-call still spends it; a refusal
// the provider does not bill is taken off again.
@Service
class AnalysisUsageLedger(
    private val usage: AnalysisUsageRepository,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun today(): AnalysisUsage? = usage.findByUsageDate(clock.todayInSeoul())

    @Transactional(readOnly = true)
    fun remainingCalls(
        dailyCalls: Int,
        dailyTokens: Int,
    ): Int {
        val today = today() ?: return dailyCalls
        if (today.inputTokens.toLong() + today.outputTokens >= dailyTokens) return 0
        return (dailyCalls - today.calls).coerceAtLeast(0)
    }

    // Returns the Seoul day it counted on, so a refusal can be taken off that same day.
    @Transactional
    fun recordCall(): LocalDate = clock.todayInSeoul().also { add(it, calls = 1, inputTokens = 0, outputTokens = 0) }

    // A provider refusal (rate limit, overload, revoked key) is not billed, so the probes made while it lasts do not
    // fill the day's call cap.
    @Transactional
    fun forgetCall(day: LocalDate) {
        usage.forgetCall(day)
    }

    @Transactional
    fun recordTokens(
        inputTokens: Int,
        outputTokens: Int,
    ) = add(clock.todayInSeoul(), calls = 0, inputTokens = inputTokens, outputTokens = outputTokens)

    private fun add(
        day: LocalDate,
        calls: Int,
        inputTokens: Int,
        outputTokens: Int,
    ) {
        usage.add(
            id = UuidVersion7Strategy.INSTANCE.generateUuid(null),
            usageDate = day,
            calls = calls,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            now = clock.instant(),
        )
    }
}
