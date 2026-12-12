package app.gettruffle.domain.ingestion.service

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class IngestionGuardTest {
    @Test
    fun `유효한 공고가 0건이면 의심한다`() {
        assertEquals("no valid announcements", IngestionGuard.suspicion(0, null, 0.5))
        assertEquals("no valid announcements", IngestionGuard.suspicion(0, 132, 0.5))
    }

    @Test
    fun `직전 성공보다 절반 넘게 줄면 의심하고 정확히 절반이면 받아들인다`() {
        assertEquals("valid announcements dropped from 100 to 49", IngestionGuard.suspicion(49, 100, 0.5))
        assertNull(IngestionGuard.suspicion(50, 100, 0.5))
    }

    @Test
    fun `첫 실행이거나 늘었으면 받아들인다`() {
        assertNull(IngestionGuard.suspicion(20, null, 0.5))
        assertNull(IngestionGuard.suspicion(140, 132, 0.5))
    }
}
