package app.gettruffle.global.common.time

import org.junit.jupiter.api.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SeoulTest {
    @Test
    fun `오늘은 서울 자정에 바뀐다`() {
        val beforeMidnight = Clock.fixed(Instant.parse("2026-12-13T14:59:59Z"), ZoneOffset.UTC)
        val atMidnight = Clock.fixed(Instant.parse("2026-12-13T15:00:00Z"), ZoneOffset.UTC)

        assertEquals(LocalDate.of(2026, 12, 13), beforeMidnight.todayInSeoul())
        assertEquals(LocalDate.of(2026, 12, 14), atMidnight.todayInSeoul())
    }

    @Test
    fun `하루 범위는 서울 0시부터 다음 날 0시 전까지다`() {
        val range = LocalDate.of(2026, 12, 13).seoulRange()

        assertEquals(Instant.parse("2026-12-12T15:00:00Z"), range.start)
        assertEquals(Instant.parse("2026-12-13T15:00:00Z"), range.endExclusive)
        assertTrue(Instant.parse("2026-12-13T14:59:59Z") in range)
        assertFalse(Instant.parse("2026-12-13T15:00:00Z") in range)
    }

    @Test
    fun `한 달 범위는 서울 1일 0시부터 다음 달 1일 0시 전까지다`() {
        val range = YearMonth.of(2026, 12).seoulRange()

        assertEquals(Instant.parse("2026-11-30T15:00:00Z"), range.start)
        assertEquals(Instant.parse("2026-12-31T15:00:00Z"), range.endExclusive)
        assertFalse(Instant.parse("2026-11-30T14:59:59Z") in range)
        assertTrue(Instant.parse("2026-11-30T15:00:00Z") in range)
    }
}
