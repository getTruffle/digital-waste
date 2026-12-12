package app.gettruffle.domain.ingestion.service

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

// Runs even when collection is switched off: retention is a promise about stored data, not about collecting.
@Service
class IngestionRetentionSchedule(
    private val retention: IngestionRetention,
) {
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    fun purge() {
        retention.purge()
    }
}
