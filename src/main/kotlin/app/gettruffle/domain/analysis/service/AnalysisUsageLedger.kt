package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.entity.AnalysisUsage
import app.gettruffle.domain.analysis.repository.AnalysisUsageRepository
import app.gettruffle.global.common.time.todayInSeoul
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock

// Daily LLM budget per Seoul day. A call is counted before it is made, so a crash mid-call still spends it.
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

    @Transactional
    fun recordCall() = add(calls = 1, inputTokens = 0, outputTokens = 0)

    @Transactional
    fun recordTokens(
        inputTokens: Int,
        outputTokens: Int,
    ) = add(calls = 0, inputTokens = inputTokens, outputTokens = outputTokens)

    private fun add(
        calls: Int,
        inputTokens: Int,
        outputTokens: Int,
    ) {
        usage.add(
            id = UuidVersion7Strategy.INSTANCE.generateUuid(null),
            usageDate = clock.todayInSeoul(),
            calls = calls,
            inputTokens = inputTokens,
            outputTokens = outputTokens,
            now = clock.instant(),
        )
    }
}
