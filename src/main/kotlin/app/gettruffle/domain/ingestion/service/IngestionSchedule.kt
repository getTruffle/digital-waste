package app.gettruffle.domain.ingestion.service

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
@ConditionalOnProperty(name = ["app.ingestion.enabled"], havingValue = "true")
class IngestionSchedule(
    private val ingestion: AnnouncementIngestion,
    private val retention: IngestionRetention,
) {
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Seoul")
    fun run() = ingestion.runAll()

    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    fun purge() {
        retention.purge()
    }
}
