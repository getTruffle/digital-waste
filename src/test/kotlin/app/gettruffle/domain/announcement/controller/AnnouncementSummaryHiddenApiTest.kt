package app.gettruffle.domain.announcement.controller

import app.gettruffle.domain.analysis.service.AnalysisWorker
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.FakeLanguageModel
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.get

@TestPropertySource(properties = ["app.announcement.summary-hidden-sources=K_STARTUP"])
class AnnouncementSummaryHiddenApiTest : IntegrationTest() {
    @Autowired
    private lateinit var worker: AnalysisWorker

    @Autowired
    private lateinit var profiles: AnnouncementProfiles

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
        mockMvc.get("/api/v1/announcements").andExpect {
            jsonPath("$.items[0].aiSummary.status") { value("hidden") }
            jsonPath("$.items[0].aiSummary.benefit") { value(null) }
        }
    }

    @Test
    fun `요약을 끈 출처는 분석의 대출 판단도 쓰지 않고 제목 규칙만 따른다`() {
        val body = "$ANALYSIS_BODY\n\n[지원 조건]\n연 2% 저금리 융자 지원"
        val id = createAnnouncement(bodyText = body)
        val input =
            ProfileInput(id, Source.K_STARTUP, "공고", null, null, null, null, false, "", emptyMap(), "0".repeat(64))
        val draft =
            ProfileDraft(
                AnnouncementKind.SUPPORT_PROGRAM,
                ApplicantType.UNKNOWN,
                PeriodType.DATED,
                LinkKind.ANNOUNCEMENT,
                loan = false,
                interestFields = emptyList(),
                places = emptyList(),
                regions = emptyList(),
                conditions = emptyMap(),
                sections = emptyList(),
            )
        profiles.save(input, 1, draft)
        fakeModel.responder = {
            FakeLanguageModel.respond(
                fixture("llm/valid.json")
                    .replace("\"newLoan\": false", "\"newLoan\": true")
                    .replace("\"newLoanEvidence\": null", "\"newLoanEvidence\": \"연 2% 저금리 융자 지원\""),
            )
        }

        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect { jsonPath("$.profile.loan") { value(false) } }
    }
}
