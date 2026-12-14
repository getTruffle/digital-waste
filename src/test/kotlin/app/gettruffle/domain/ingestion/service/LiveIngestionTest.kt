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

// Run with ./gradlew liveTest only, after the owner approves: every portal source twice into the test database.
@Tag("live")
class LiveIngestionTest : IntegrationTest() {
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
    fun `실제 공공 API 응답을 두 번 적재해도 중복이 없다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")
        val sources = properties.sources
        val live =
            properties.copy(
                sources =
                    IngestionProperties.Sources(
                        kStartup = sources.kStartup.copy(enabled = true, apiKey = key),
                        bizinfo = sources.bizinfo.copy(enabled = true, apiKey = key),
                        scholarship = sources.scholarship.copy(enabled = true, apiKey = key),
                        gov24 = sources.gov24.copy(enabled = true, apiKey = key),
                        bizinfoEvent = sources.bizinfoEvent.copy(enabled = true, apiKey = key),
                        socialEnterprise = sources.socialEnterprise.copy(enabled = true, apiKey = key),
                        subsidy = sources.subsidy.copy(enabled = true, apiKey = key),
                        youthCenter =
                            sources.youthCenter.copy(
                                enabled = true,
                                apiKey = LocalSecrets.require("YOUTH_CENTER_API_KEY"),
                            ),
                    ),
            )
        val clients = IngestionClients(live)
        val ingestion =
            AnnouncementIngestion(
                listOf(
                    clients.kStartupSource(mapper),
                    clients.bizinfoSource(mapper),
                    clients.scholarshipSource(mapper),
                    clients.gov24Source(mapper),
                    clients.bizinfoEventSource(mapper),
                    clients.socialEnterpriseSource(mapper),
                    clients.subsidySource(mapper, clock),
                    clients.youthCenterSource(mapper),
                ),
                runs,
                upserts,
                adminMail,
                live,
                SyncTaskExecutor(),
                clock,
            )

        ingestion.runAll()
        // The test clock starts on a Monday; a week later every source, weekly ones included, runs again.
        clock.advance(Duration.ofDays(7))
        ingestion.runAll()

        val results =
            jdbc.queryForList(
                """
                select source, status, fetched, created, updated, failed, api_calls, error_message
                from ingestion_run order by started_at, source
                """.trimIndent(),
            )
        results.forEach { log.info("live run: {}", it) }
        val perSource =
            jdbc.queryForList(
                "select source, count(*) as rows from announcement group by source order by source",
            )
        val distinct =
            jdbc.queryForObject(
                "select count(distinct (source, external_id)) from announcement",
                Int::class.java,
            )
        val total = jdbc.queryForObject("select count(*) from announcement", Int::class.java)
        val duplicates =
            jdbc.queryForObject(
                "select count(*) from announcement where duplicate_of_id is not null",
                Int::class.java,
            )
        log.info(
            "announcements: perSource={} total={} distinct={} crossSourceCandidates={}",
            perSource,
            total,
            distinct,
            duplicates,
        )
        assertEquals(List(16) { "SUCCEEDED" }, results.map { it["status"] })
        assertEquals(total, distinct)
        assertEquals(List(8) { 0 }, results.drop(8).map { it["created"] })
    }
}
