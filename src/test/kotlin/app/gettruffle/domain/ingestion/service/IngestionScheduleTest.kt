package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.task.TaskExecutor

class IngestionScheduleTest : IntegrationTest() {
    @Autowired
    private lateinit var ingestion: AnnouncementIngestion

    @Autowired
    private lateinit var properties: IngestionProperties

    private val tasks = mutableListOf<Runnable>()
    private val executor = TaskExecutor { tasks += it }

    @Test
    fun `시작 시 수집 설정이 꺼져 있으면 기동할 때 수집하지 않는다`() {
        IngestionSchedule(ingestion, properties.copy(runOnStartup = false), executor).runOnStartup()

        assertEquals(0, tasks.size)
    }

    @Test
    fun `시작 시 수집 설정이 켜져 있으면 기동 스레드 밖에서 한 번 수집을 맡긴다`() {
        IngestionSchedule(ingestion, properties.copy(runOnStartup = true), executor).runOnStartup()

        assertEquals(1, tasks.size)
    }
}
