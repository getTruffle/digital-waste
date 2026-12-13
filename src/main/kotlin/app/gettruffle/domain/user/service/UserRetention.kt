package app.gettruffle.domain.user.service

import app.gettruffle.domain.user.repository.ActivityEventRepository
import app.gettruffle.domain.user.repository.WithdrawalLogRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

@Service
class UserRetention(
    private val withdrawals: WithdrawalLogRepository,
    private val activities: ActivityEventRepository,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun purge() {
        val now = clock.instant()
        val withdrawn = inBatches { withdrawals.deleteDeletedBefore(now.minus(WITHDRAWAL_KEEP), BATCH) }
        val events = inBatches { activities.deleteOccurredBefore(now.minus(ACTIVITY_KEEP), BATCH) }
        log.info("User records purged: withdrawals={} activityEvents={}", withdrawn, events)
    }

    // Small batches, each committed on its own, so a large backlog never holds one long transaction.
    private fun inBatches(delete: () -> Int): Int {
        var total = 0
        while (true) {
            val deleted = transactions.execute { delete() }
            total += deleted
            if (deleted < BATCH) return total
        }
    }

    companion object {
        // Longer than backups are kept, so every backup that still holds a withdrawn member can be cleaned again.
        val WITHDRAWAL_KEEP: Duration = Duration.ofDays(30)
        val ACTIVITY_KEEP: Duration = Duration.ofDays(365)
        const val BATCH = 1_000
    }
}
