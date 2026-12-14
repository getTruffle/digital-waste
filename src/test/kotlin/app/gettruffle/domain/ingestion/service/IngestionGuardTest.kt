package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.ingestion.dto.DailyScan
import org.junit.jupiter.api.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IngestionGuardTest {
    @Test
    fun `유효한 공고가 0건이면 의심한다`() {
        assertEquals("no valid announcements", IngestionGuard.suspicion(0, 0, null, 0, 0.5))
        assertEquals("no valid announcements", IngestionGuard.suspicion(0, 0, 132, 0, 0.5))
        // Only closed ids and nothing open is still an empty list.
        assertEquals("no valid announcements", IngestionGuard.suspicion(0, 40, 40, 0, 0.5))
    }

    @Test
    fun `기준 실행보다 절반 넘게 줄면 의심하고 정확히 절반이면 받아들인다`() {
        assertEquals("valid announcements dropped from 100 to 49", IngestionGuard.suspicion(49, 49, 100, 0, 0.5))
        assertNull(IngestionGuard.suspicion(50, 50, 100, 0, 0.5))
    }

    @Test
    fun `첫 실행이거나 늘었으면 받아들인다`() {
        assertNull(IngestionGuard.suspicion(20, 20, null, 0, 0.5))
        assertNull(IngestionGuard.suspicion(140, 140, 132, 0, 0.5))
    }

    @Test
    fun `마감 id로 온 정책도 건수에 들어가 대량 마감을 급감으로 보지 않는다`() {
        assertNull(IngestionGuard.suspicion(1443, 1443 + 1600, 3043, 0, 0.5))
    }

    @Test
    fun `기준 실행 뒤 접수 기간이 끝난 공고는 급감으로 세지 않는다`() {
        // K-Startup on 2027-01-01: 77 recruiting on 12-31, 56 of them ended that day, 21 left.
        assertNull(IngestionGuard.suspicion(21, 21, 77, 56, 0.5))
        assertEquals(
            "valid announcements dropped from 77 (21 after 56 ended) to 10",
            IngestionGuard.suspicion(10, 10, 77, 56, 0.5),
        )
        assertNull(IngestionGuard.suspicion(3, 3, 77, 90, 0.5))
    }

    @Test
    fun `증분 출처가 평일 사흘 연속 원본을 하나도 읽지 못하면 조용한 고장으로 보고 주말은 건너뛴다`() {
        fun day(
            date: String,
            scanned: Long,
        ) = object : DailyScan {
            override fun getDay() = LocalDate.parse(date)

            override fun getScanned() = scanned
        }

        // 2026-12-14 is a Monday; the weekend in between does not count.
        val quiet = listOf(day("2026-12-14", 0), day("2026-12-13", 0), day("2026-12-11", 0), day("2026-12-10", 0))
        assertEquals("no rows read on 3 weekdays in a row (2026-12-10 to 2026-12-14)", IngestionGuard.silence(quiet))
        assertNull(IngestionGuard.silence(listOf(day("2026-12-14", 0), day("2026-12-11", 0), day("2026-12-10", 4))))
        assertNull(IngestionGuard.silence(listOf(day("2026-12-14", 0), day("2026-12-11", 0))))
        // Quiet Wednesday to Friday, but the feed answered on Saturday.
        val recovered = listOf(day("2026-12-12", 7), day("2026-12-11", 0), day("2026-12-10", 0), day("2026-12-09", 0))
        assertNull(IngestionGuard.silence(recovered))
    }
}
