package app.gettruffle.domain.ingestion.service

import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals

class IngestionRetentionTest : IntegrationTest() {
    @Autowired
    private lateinit var retention: IngestionRetention

    @Test
    fun `90일을 넘긴 수집 이력만 지운다`() {
        val expired = insertRun(clock.instant().minus(Duration.ofDays(90)).minusSeconds(1))
        val kept = insertRun(clock.instant().minus(Duration.ofDays(90)).plusSeconds(1))

        val deleted = retention.purge()

        assertEquals(1, deleted)
        assertEquals(listOf(kept), jdbc.queryForList("select id from ingestion_run", UUID::class.java))
        assertEquals(
            0,
            jdbc.queryForObject("select count(*) from ingestion_run where id = ?", Int::class.java, expired),
        )
    }

    @Test
    fun `지울 것이 많으면 묶음으로 나눠 모두 지운다`() {
        val old = clock.instant().minus(Duration.ofDays(100))
        jdbc.update(
            """
            insert into ingestion_run (id, source, started_at, status, fetched, created, updated, failed, api_calls, created_at, updated_at)
            select gen_random_uuid(), 'K_STARTUP', ?, 'SUCCEEDED', 0, 0, 0, 0, 1, ?, ?
            from generate_series(1, ?)
            """.trimIndent(),
            old.atOffset(ZoneOffset.UTC),
            old.atOffset(ZoneOffset.UTC),
            old.atOffset(ZoneOffset.UTC),
            IngestionRetention.BATCH + 5,
        )

        val deleted = retention.purge()

        assertEquals(IngestionRetention.BATCH + 5, deleted)
        assertEquals(0, jdbc.queryForObject("select count(*) from ingestion_run", Int::class.java))
    }

    private fun insertRun(startedAt: Instant): UUID {
        val id = UUID.randomUUID()
        jdbc.update(
            """
            insert into ingestion_run (id, source, started_at, status, fetched, created, updated, failed, api_calls, created_at, updated_at)
            values (?, 'K_STARTUP', ?, 'SUCCEEDED', 0, 0, 0, 0, 1, ?, ?)
            """.trimIndent(),
            id,
            startedAt.atOffset(ZoneOffset.UTC),
            startedAt.atOffset(ZoneOffset.UTC),
            startedAt.atOffset(ZoneOffset.UTC),
        )
        return id
    }
}
