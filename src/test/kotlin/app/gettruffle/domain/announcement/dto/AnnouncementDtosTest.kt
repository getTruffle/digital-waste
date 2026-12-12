package app.gettruffle.domain.announcement.dto

import app.gettruffle.support.draft
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AnnouncementDtosTest {
    @ParameterizedTest
    @CsvSource(
        "2026-12-10, 2026-12-20, 2026-12-09, UPCOMING",
        "2026-12-10, 2026-12-20, 2026-12-10, OPEN",
        "2026-12-10, 2026-12-20, 2026-12-20, OPEN",
        "2026-12-10, 2026-12-20, 2026-12-21, CLOSED",
        "2026-12-10,           , 2030-01-01, OPEN",
        "          , 2026-12-20, 2026-01-01, OPEN",
        "          ,           , 2026-12-21, OPEN",
    )
    fun `모집 상태는 접수 기간과 오늘 날짜로 정해지고 양 끝 날짜를 포함한다`(
        start: LocalDate?,
        end: LocalDate?,
        today: LocalDate,
        expected: AnnouncementStatus,
    ) {
        val status = AnnouncementStatus.of(start, end, today)

        assertEquals(expected, status)
    }

    @Test
    fun `정규화 결과가 테이블 제약을 어기면 만들 수 없다`() {
        val invalid =
            listOf(
                { draft(externalId = " ") },
                { draft(title = "가".repeat(AnnouncementDraft.MAX_TITLE + 1)) },
                { draft(category = "가".repeat(AnnouncementDraft.MAX_CATEGORY + 1)) },
                { draft(applyStartDate = LocalDate.parse("2027-01-01"), applyEndDate = LocalDate.parse("2026-12-31")) },
                { draft(rolling = true) },
                { draft().copy(originalUrl = "javascript:alert(1)") },
            )

        invalid.forEach { assertFailsWith<IllegalArgumentException> { it() } }
    }

    @Test
    fun `원문 링크 규칙은 외부 id를 인코딩해 붙인다`() {
        val url = Source.K_STARTUP.originalUrl("17&99")

        assertEquals("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=17%2699", url)
    }
}
