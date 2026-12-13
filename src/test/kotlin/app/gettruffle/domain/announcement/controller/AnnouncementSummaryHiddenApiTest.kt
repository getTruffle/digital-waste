package app.gettruffle.domain.announcement.controller

import app.gettruffle.domain.analysis.service.AnalysisWorker
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.get

@TestPropertySource(properties = ["app.announcement.summary-hidden-sources=K_STARTUP"])
class AnnouncementSummaryHiddenApiTest : IntegrationTest() {
    @Autowired
    private lateinit var worker: AnalysisWorker

    @Test
    fun `요약을 끈 출처는 분석이 있어도 내용 없이 숨김으로 둔다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            status { isOk() }
            jsonPath("$.aiSummary.status") { value("hidden") }
            jsonPath("$.aiSummary.target") { value(null) }
            jsonPath("$.aiSummary.benefit") { value(null) }
            jsonPath("$.aiSummary.documents") { isEmpty() }
            jsonPath("$.aiSummary.notice") { value(null) }
        }
    }
}
