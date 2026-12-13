package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.ingestion.config.IngestionProperties
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.context.event.ApplicationReadyEvent
import org.springframework.context.event.EventListener
import org.springframework.core.task.TaskExecutor
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
@ConditionalOnProperty(name = ["app.ingestion.enabled"], havingValue = "true")
class IngestionSchedule(
    private val ingestion: AnnouncementIngestion,
    private val properties: IngestionProperties,
    private val ingestionExecutor: TaskExecutor,
) {
    @Scheduled(cron = "0 0 5 * * *", zone = "Asia/Seoul")
    fun run() = ingestion.runAll()

    // A first-run convenience (an empty database, a new server): collect once as soon as the app is up, off the
    // startup thread, instead of waiting for the next 05:00.
    @EventListener(ApplicationReadyEvent::class)
    fun runOnStartup() {
        if (properties.runOnStartup) ingestionExecutor.execute { run() }
    }
}
