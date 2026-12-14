package app.gettruffle.domain.analysis.service

import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals

class AnalysisRetentionTest : IntegrationTest() {
    @Autowired
    private lateinit var retention: AnalysisRetention

    @Test
    fun `현재 분석으로 바뀐 지 90일이 지난 이전 분석만 지우고 현재 분석은 남긴다`() {
        val id = createAnnouncement()
        val now = clock.instant()
        val replacedAt = now.minus(Duration.ofDays(91))
        val old =
            insertAnalysis(id, "v2", "stale-hash", "SUCCEEDED", "test-model", replacedAt.minus(Duration.ofDays(5)))
        val failed = insertAnalysis(id, "v3", null, "FAILED", null, replacedAt.minus(Duration.ofDays(1)))
        val current = insertAnalysis(id, "v4", null, "SUCCEEDED", "test-model", replacedAt)

        assertEquals(2, retention.purge())

        assertEquals(listOf(current), ids(id))
        assertEquals(0, ids(id).count { it == old || it == failed })
    }

    @Test
    fun `바뀐 지 90일이 안 됐거나 대신할 실제 분석이 없으면 남긴다`() {
        val recent = createAnnouncement()
        val now = clock.instant()
        val before = insertAnalysis(recent, "v3", null, "SUCCEEDED", "test-model", now.minus(Duration.ofDays(120)))
        insertAnalysis(recent, "v4", null, "SUCCEEDED", "test-model", now.minus(Duration.ofDays(89)))

        val stubOnly = createAnnouncement()
        val real = insertAnalysis(stubOnly, "v3", null, "SUCCEEDED", "test-model", now.minus(Duration.ofDays(200)))
        insertAnalysis(stubOnly, "v4", null, "SUCCEEDED", "stub", now.minus(Duration.ofDays(150)))

        assertEquals(0, retention.purge())

        assertEquals(true, before in ids(recent))
        assertEquals(true, real in ids(stubOnly))
    }

    private fun ids(announcementId: UUID): List<UUID> =
        jdbc
            .queryForList(
                "select id from announcement_analysis where announcement_id = ?",
                UUID::class.java,
                announcementId,
            ).filterNotNull()

    // A null hash means the announcement's current text.
    private fun insertAnalysis(
        announcementId: UUID,
        promptVersion: String,
        contentHash: String?,
        status: String,
        model: String?,
        completedAt: Instant,
    ): UUID {
        val id = UUID.randomUUID()
        val at = completedAt.atOffset(ZoneOffset.UTC)
        jdbc.update(
            """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, flags, model,
                completed_at, created_at, updated_at
            )
            select ?, a.id, coalesce(?, a.content_hash), ?, ?, 1, '{"truncated":false}'::jsonb, ?, ?, ?, ?
            from announcement a where a.id = ?
            """.trimIndent(),
            id,
            contentHash?.padEnd(64, '0'),
            promptVersion,
            status,
            model,
            at,
            at,
            at,
            announcementId,
        )
        return id
    }
}
