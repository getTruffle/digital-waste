package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.announcement.service.AnnouncementUpserts
import app.gettruffle.domain.ingestion.client.IngestionClients
import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.task.SyncTaskExecutor
import tools.jackson.databind.json.JsonMapper
import java.time.Duration
import kotlin.test.assertEquals

// Run with ./gradlew liveTest only, after the owner approves: two real K-Startup runs into the test database (two API calls in total).
@Tag("live")
class KStartupLiveIngestionTest : IntegrationTest() {
    private val log = LoggerFactory.getLogger(javaClass)

    @Autowired
    private lateinit var runs: IngestionRuns

    @Autowired
    private lateinit var upserts: AnnouncementUpserts

    @Autowired
    private lateinit var adminMail: AdminMail

    @Autowired
    private lateinit var properties: IngestionProperties

    @Autowired
    private lateinit var mapper: JsonMapper

    @Test
    fun `실제 K-Startup 응답을 두 번 적재해도 중복이 없다`() {
        val settings =
            properties.sources.kStartup.copy(
                enabled = true,
                apiKey = LocalSecrets.require("DATA_GO_KR_API_KEY"),
            )
        val live = properties.copy(sources = IngestionProperties.Sources(settings))
        val source = IngestionClients(live).kStartupSource(mapper)
        val ingestion = AnnouncementIngestion(listOf(source), runs, upserts, adminMail, live, SyncTaskExecutor(), clock)

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        val results =
            jdbc.queryForList(
                "select status, fetched, created, updated, failed, api_calls, error_message from ingestion_run order by started_at",
            )
        results.forEach { log.info("live run: {}", it) }
        val rows = jdbc.queryForObject("select count(*) from announcement", Int::class.java)
        val distinct =
            jdbc.queryForObject(
                "select count(distinct (source, external_id)) from announcement",
                Int::class.java,
            )
        log.info("announcements: rows={} distinct={}", rows, distinct)
        assertEquals(listOf("SUCCEEDED", "SUCCEEDED"), results.map { it["status"] })
        assertEquals(rows, distinct)
        assertEquals(0, results[1]["created"])
    }
}
