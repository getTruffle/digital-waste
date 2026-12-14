package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.repository.AnnouncementAnalysisRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

// Earlier analyses stay 90 days after a newer one replaced them (09). Review records will keep theirs once they exist.
@Service
class AnalysisRetention(
    private val analyses: AnnouncementAnalysisRepository,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // Deletes in small batches so a large backlog never holds one long transaction.
    fun purge(): Int {
        val cutoff = clock.instant().minus(KEEP)
        var total = 0
        while (true) {
            val deleted =
                transactions.execute { analyses.deleteSupersededBefore(cutoff, StubLanguageModel.MODEL, BATCH) }
            total += deleted
            if (deleted < BATCH) break
        }
        log.info("Superseded analyses purged: deleted={} cutoff={}", total, cutoff)
        return total
    }

    companion object {
        val KEEP: Duration = Duration.ofDays(90)
        const val BATCH = 1_000
    }
}
