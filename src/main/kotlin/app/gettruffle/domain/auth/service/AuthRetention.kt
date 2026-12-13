package app.gettruffle.domain.auth.service

import app.gettruffle.domain.auth.config.AuthProperties
import app.gettruffle.domain.auth.repository.MagicLinkRepository
import app.gettruffle.domain.auth.repository.UserSessionRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

@Service
class AuthRetention(
    private val sessions: UserSessionRepository,
    private val links: MagicLinkRepository,
    private val properties: AuthProperties,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun purge() {
        val now = clock.instant()
        val idleCutoff = now.minus(properties.session.idleTimeout)
        val closed = inBatches { sessions.deleteInactive(now, idleCutoff, BATCH) }
        val expired = inBatches { links.deleteExpiredBefore(now.minus(LINK_KEEP_AFTER_EXPIRY), BATCH) }
        log.info("Auth data purged: sessions={} links={}", closed, expired)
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
        // A link is spent or expired within minutes; a week of rows is enough to answer "did my link go out".
        val LINK_KEEP_AFTER_EXPIRY: Duration = Duration.ofDays(7)
        const val BATCH = 1_000
    }
}
