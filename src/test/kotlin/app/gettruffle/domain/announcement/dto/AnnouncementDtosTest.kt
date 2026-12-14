package app.gettruffle.domain.announcement.dto

import app.gettruffle.support.draft
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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
        val status = AnnouncementStatus.of(start, end, today, null)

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

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?pbancSn=1",
            "https://www.k-startup.go.kr@evil.example/",
            "https://user@www.k-startup.go.kr/",
            "https://www.k-startup.go.kr:8443/",
            "https://k-startup.go.kr.evil.example/",
            "https://evil.example/?u=https://www.k-startup.go.kr/",
            "//www.k-startup.go.kr/",
            "not a url",
        ],
    )
    fun `원문 링크는 출처 공식 호스트의 평범한 https 주소만 받는다`(url: String) {
        assertFalse(Source.K_STARTUP.isOfficialUrl(url))
        assertFailsWith<IllegalArgumentException> { draft().copy(originalUrl = url) }
    }

    @Test
    fun `공식 상세 링크는 받는다`() {
        assertTrue(Source.K_STARTUP.isOfficialUrl(Source.K_STARTUP.originalUrl("179986")))
    }

    @Test
    fun `원문 링크 규칙은 외부 id를 인코딩해 붙인다`() {
        val url = Source.K_STARTUP.originalUrl("17&99")

        assertEquals("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=17%2699", url)
    }
}
