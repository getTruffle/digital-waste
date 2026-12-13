package app.gettruffle.domain.user.service

import app.gettruffle.domain.user.repository.ActivityEventRepository
import app.gettruffle.domain.user.repository.WithdrawalLogRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration

@Service
class UserRetention(
    private val withdrawals: WithdrawalLogRepository,
    private val activities: ActivityEventRepository,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional
    fun purge() {
        val now = clock.instant()
        val withdrawn = withdrawals.deleteDeletedBefore(now.minus(WITHDRAWAL_KEEP))
        val events = activities.deleteOccurredBefore(now.minus(ACTIVITY_KEEP))
        log.info("User records purged: withdrawals={} activityEvents={}", withdrawn, events)
    }

    companion object {
        // Longer than backups are kept, so every backup that still holds a withdrawn member can be cleaned again.
        val WITHDRAWAL_KEEP: Duration = Duration.ofDays(30)
        val ACTIVITY_KEEP: Duration = Duration.ofDays(365)
    }
}
