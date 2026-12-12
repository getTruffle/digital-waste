package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.ingestion.repository.IngestionRunRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

@Service
class IngestionRetention(
    private val runs: IngestionRunRepository,
    private val transactions: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // Deletes in small batches so a large backlog never holds one long transaction.
    fun purge(): Int {
        val cutoff = clock.instant().minus(KEEP)
        var total = 0
        while (true) {
            val deleted = transactions.execute { runs.deleteStartedBefore(cutoff, BATCH) }
            total += deleted
            if (deleted < BATCH) break
        }
        log.info("Ingestion runs purged: deleted={} cutoff={}", total, cutoff)
        return total
    }

    companion object {
        val KEEP: Duration = Duration.ofDays(90)
        const val BATCH = 1_000
    }
}
