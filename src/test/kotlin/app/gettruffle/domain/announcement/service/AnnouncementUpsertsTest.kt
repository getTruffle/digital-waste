package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.dto.UpsertOutcome
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.draft
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class AnnouncementUpsertsTest : IntegrationTest() {
    @Autowired
    private lateinit var upserts: AnnouncementUpserts

    @Test
    fun `같은 공고를 두 번 넣어도 한 행이고 두 번째는 변경 없음이다`() {
        val first = upserts.upsert(draft())
        val second = upserts.upsert(draft())

        assertEquals(UpsertOutcome.CREATED, first)
        assertEquals(UpsertOutcome.UNCHANGED, second)
        assertEquals(1, count())
    }

    @Test
    fun `본문이 바뀌면 갱신이고 해시와 수정 시각이 바뀐다`() {
        upserts.upsert(draft())
        val before = row()
        clock.advance(Duration.ofDays(1))

        val outcome = upserts.upsert(draft(bodyText = "[공고 내용]\n모집 인원이 늘었습니다."))

        val after = row()
        assertEquals(UpsertOutcome.UPDATED, outcome)
        assertEquals(clock.instant(), after.updatedAt)
        assertEquals(clock.instant(), after.lastSeenAt)
        assertEquals(before.firstSeenAt, after.firstSeenAt)
        assertNotEquals(before.contentHash, after.contentHash)
        assertEquals("[공고 내용]\n모집 인원이 늘었습니다.", after.bodyText)
    }

    @Test
    fun `분석에 쓰지 않는 원본 필드만 바뀌면 변경 없음이고 원본과 마지막 확인 시각만 바뀐다`() {
        upserts.upsert(draft())
        val before = row()
        clock.advance(Duration.ofDays(1))

        val outcome = upserts.upsert(draft(rawPayload = """{"pbanc_sn":179986,"prch_cnpl_no":"0212345678"}"""))

        val after = row()
        assertEquals(UpsertOutcome.UNCHANGED, outcome)
        assertEquals(before.updatedAt, after.updatedAt)
        assertEquals(clock.instant(), after.lastSeenAt)
        assertEquals(before.contentHash, after.contentHash)
        assertEquals(
            "0212345678",
            jdbc.queryForObject("select raw_payload ->> 'prch_cnpl_no' from announcement", String::class.java),
        )
    }

    @Test
    fun `같은 출처의 비슷한 공고는 중복 후보로 표시하지 않는다`() {
        upserts.upsert(draft(externalId = "1"))
        upserts.upsert(draft(externalId = "2"))

        val marked =
            jdbc.queryForObject(
                "select count(*) from announcement where duplicate_of_id is not null",
                Int::class.java,
            )
        assertEquals(0, marked)
        assertEquals(2, count())
    }

    @Test
    fun `다른 출처에 제목, 기관, 마감일이 같은 공고가 있으면 먼저 본 공고를 중복 후보로 가리킨다`() {
        upserts.upsert(draft(externalId = "179986", source = Source.K_STARTUP, title = "2027년 창업중심대학 모집 공고"))
        clock.advance(Duration.ofHours(1))

        val outcome =
            upserts.upsert(
                draft(externalId = "PBLN_000000000128359", source = Source.BIZINFO, title = "[2027년] 창업중심대학 모집공고"),
            )

        assertEquals(UpsertOutcome.CREATED, outcome)
        val pointer =
            jdbc.queryForMap(
                """
                select dup.external_id as duplicate, orig.external_id as original
                from announcement dup join announcement orig on orig.id = dup.duplicate_of_id
                """.trimIndent(),
            )
        assertEquals("PBLN_000000000128359", pointer["duplicate"])
        assertEquals("179986", pointer["original"])
    }

    @Test
    fun `마감일이나 기관이 다르면 중복 후보가 아니다`() {
        upserts.upsert(draft(externalId = "1", source = Source.K_STARTUP))
        upserts.upsert(
            draft(externalId = "PBLN_1", source = Source.BIZINFO, applyEndDate = LocalDate.parse("2027-01-31")),
        )
        upserts.upsert(draft(externalId = "PBLN_2", source = Source.BIZINFO, organization = "중소벤처기업진흥공단"))

        assertEquals(
            0,
            jdbc.queryForObject("select count(*) from announcement where duplicate_of_id is not null", Int::class.java),
        )
    }

    private fun count(): Int = jdbc.queryForObject("select count(*) from announcement", Int::class.java) ?: 0

    private fun row(): Row =
        jdbc.queryForObject(
            "select content_hash, body_text, first_seen_at, last_seen_at, updated_at from announcement",
        ) { rs, _ ->
            Row(
                contentHash = rs.getString("content_hash"),
                bodyText = rs.getString("body_text"),
                firstSeenAt = rs.getTimestamp("first_seen_at").toInstant(),
                lastSeenAt = rs.getTimestamp("last_seen_at").toInstant(),
                updatedAt = rs.getTimestamp("updated_at").toInstant(),
            )
        }

    private data class Row(
        val contentHash: String,
        val bodyText: String,
        val firstSeenAt: Instant,
        val lastSeenAt: Instant,
        val updatedAt: Instant,
    )
}
