package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired

class AnalysisScheduleTest : IntegrationTest() {
    @Autowired
    private lateinit var worker: AnalysisWorker

    @Autowired
    private lateinit var properties: AnalysisProperties

    @Test
    fun `모든 호출이 성공한 꽉 찬 실행 뒤에는 쉬지 않고 이어서 적체를 비운다`() {
        val backlog = properties.concurrency * 2 + 5
        repeat(backlog) { createAnnouncement(bodyText = ANALYSIS_BODY) }

        AnalysisSchedule(worker, properties, clock).run()

        assertEquals(backlog, status("SUCCEEDED"))
        assertEquals(backlog, fakeModel.requests().size)
    }

    @Test
    fun `실패가 하나라도 나면 이어 달리지 않아 장애 때 대기열의 시도 횟수를 한꺼번에 쓰지 않는다`() {
        repeat(properties.concurrency * 2 + 5) { createAnnouncement(bodyText = ANALYSIS_BODY) }
        fakeModel.responder = { throw IllegalStateException("provider down") }

        AnalysisSchedule(worker, properties, clock).run()

        assertEquals(properties.concurrency, fakeModel.requests().size)
        assertEquals(properties.concurrency, status("PENDING") - (properties.concurrency + 5))
    }

    private fun status(value: String) =
        checkNotNull(
            jdbc.queryForObject("select count(*) from announcement_analysis where status = ?", Int::class.java, value),
        )
}
