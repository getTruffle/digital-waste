package app.gettruffle.domain.ingestion.service

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.ValueSource
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KoreanDatesTest {
    @ParameterizedTest
    @CsvSource(
        "20261216, 2026-12-16",
        "2026-12-16, 2026-12-16",
        "2026-1-5, 2026-01-05",
        "2026-12-16 18:00, 2026-12-16",
        "2026.12.16, 2026-12-16",
        "2026. 12. 16., 2026-12-16",
        "'  20280430  ', 2028-04-30",
    )
    fun `공고에 쓰이는 날짜 형식을 읽는다`(
        raw: String,
        expected: LocalDate,
    ) {
        val parsed = KoreanDates.parse(raw)

        assertEquals(expected, parsed)
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "  ", "20261332", "20260230", "2026/12/16", "12월 16일", "상시"])
    fun `날짜가 아니거나 달력에 없는 날은 null이다`(raw: String) {
        val parsed = KoreanDates.parse(raw)

        assertNull(parsed)
    }

    @Test
    fun `null은 null이다`() {
        assertNull(KoreanDates.parse(null))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "상시", "상시모집", "예산 소진 시", "예산소진시까지", "추후 공지", "별도공지",
            "수시 접수", "선착순 접수", "모집 완료시", "모집 마감시까지", "모집규모 충족시",
        ],
    )
    fun `상시모집 표현을 알아본다`(raw: String) {
        assertTrue(KoreanDates.isRolling(raw))
    }

    @Test
    fun `날짜와 빈 값은 상시모집이 아니다`() {
        assertFalse(KoreanDates.isRolling("20271231"))
        assertFalse(KoreanDates.isRolling(""))
        assertFalse(KoreanDates.isRolling(null))
    }

    @ParameterizedTest
    @ValueSource(strings = ["모집 마감", "모집마감", "모집완료", "매월 10일 18:00까지", "세부사업별 상이"])
    fun `이미 끝났다는 뜻이거나 정기 마감인 문구는 상시모집이 아니다`(raw: String) {
        assertFalse(KoreanDates.isRolling(raw))
    }
}
