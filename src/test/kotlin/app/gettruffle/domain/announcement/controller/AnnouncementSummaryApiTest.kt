package app.gettruffle.domain.announcement.controller

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.service.AnalysisWorker
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.support.ANALYSIS_BODY
import app.gettruffle.support.FakeLanguageModel
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.fixture
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

class AnnouncementSummaryApiTest : IntegrationTest() {
    @Autowired
    private lateinit var worker: AnalysisWorker

    @Autowired
    private lateinit var profiles: AnnouncementProfiles

    @Test
    fun `분석 전이면 AI 분석 전으로, 분석되면 요약과 참고용 고지를 원문 필드와 나눠 준다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            jsonPath("$.aiSummary.status") { value("not_analyzed") }
            jsonPath("$.aiSummary.target") { value(null) }
            jsonPath("$.aiSummary.notice") { value(null) }
        }

        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            status { isOk() }
            jsonPath("$.aiSummary.status") { value("ready") }
            jsonPath("$.aiSummary.target") { value("공고일 기준 만 39세 이하 예비창업자") }
            jsonPath("$.aiSummary.benefit") { value("최대 1억 원 사업화 자금") }
            jsonPath("$.aiSummary.documents[1]") { value("신분증 사본") }
            jsonPath("$.aiSummary.notice") { value(LegalNotices.AI_SUMMARY) }
            jsonPath("$.attribution.originalUrl") { isNotEmpty() }
        }
        mockMvc.get("/api/v1/announcements").andExpect {
            jsonPath("$.items[0].aiSummary.status") { value("ready") }
            jsonPath("$.items[0].aiSummary.benefit") { value("최대 1억 원 사업화 자금") }
        }
    }

    @Test
    fun `스텁 결과와 실패한 분석은 공고에 명시 없음이 아니라 AI 분석 전이다`() {
        val stubbed = createAnnouncement(bodyText = ANALYSIS_BODY)
        val failed = createAnnouncement(bodyText = ANALYSIS_BODY, applyEndDate = LocalDate.parse("2026-12-20"))
        worker.runOnce()
        jdbc.update(
            "update announcement_analysis set model = ? where announcement_id = ?",
            StubLanguageModel.MODEL,
            stubbed,
        )
        jdbc.update("update announcement_analysis set status = 'FAILED' where announcement_id = ?", failed)

        mockMvc
            .get(
                "/api/v1/announcements/$stubbed",
            ).andExpect { jsonPath("$.aiSummary.status") { value("not_analyzed") } }
        mockMvc
            .get(
                "/api/v1/announcements/$failed",
            ).andExpect { jsonPath("$.aiSummary.status") { value("not_analyzed") } }
    }

    @Test
    fun `내용이 바뀌어 다시 분석하는 동안에는 직전 요약을 계속 보여 준다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        worker.runOnce()
        jdbc.update("update announcement set content_hash = ? where id = ?", "1".repeat(64), id)
        fakeModel.responder = { throw IllegalStateException("model down") }

        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            jsonPath("$.aiSummary.status") { value("ready") }
            jsonPath("$.aiSummary.target") { value("공고일 기준 만 39세 이하 예비창업자") }
        }
    }

    @Test
    fun `바뀐 내용의 재분석이 끝내 실패하면 옛 요약을 내리고 AI 분석 전으로 둔다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        worker.runOnce()
        jdbc.update("update announcement set content_hash = ? where id = ?", "1".repeat(64), id)
        fakeModel.responder = { throw IllegalStateException("model down") }

        repeat(3) {
            worker.runOnce()
            clock.advance(Duration.ofMinutes(10))
        }

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            jsonPath("$.aiSummary.status") { value("not_analyzed") }
            jsonPath("$.aiSummary.target") { value(null) }
        }
    }

    @Test
    fun `대출 표시는 제목 규칙이나 근거가 확인된 분석 중 하나라도 대출이면 켠다`() {
        val body = "$ANALYSIS_BODY\n\n[지원 조건]\n연 2% 저금리 융자 지원"
        val id = createAnnouncement(bodyText = body)
        saveProfile(id, loan = false)
        fakeModel.responder = {
            FakeLanguageModel.respond(
                fixture("llm/valid.json")
                    .replace("\"newLoan\": false", "\"newLoan\": true")
                    .replace("\"newLoanEvidence\": null", "\"newLoanEvidence\": \"연 2% 저금리 융자 지원\"")
                    .replace("\"최대 1억 원 사업화 자금\"", "\"연 2% 저금리 융자 지원\""),
            )
        }

        mockMvc.get("/api/v1/announcements/$id").andExpect { jsonPath("$.profile.loan") { value(false) } }
        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect { jsonPath("$.profile.loan") { value(true) } }
    }

    @Test
    fun `분석이 대출 아님이라고 해도 제목 규칙의 대출 표시는 지우지 않는다`() {
        val id = createAnnouncement(bodyText = ANALYSIS_BODY)
        saveProfile(id, loan = true)

        worker.runOnce()

        mockMvc.get("/api/v1/announcements/$id").andExpect { jsonPath("$.profile.loan") { value(true) } }
    }

    private fun saveProfile(
        id: UUID,
        loan: Boolean,
    ) {
        val input =
            ProfileInput(id, Source.K_STARTUP, "공고", null, null, null, null, false, "", emptyMap(), "0".repeat(64))
        val draft =
            ProfileDraft(
                kind = AnnouncementKind.SUPPORT_PROGRAM,
                applicantType = ApplicantType.UNKNOWN,
                periodType = PeriodType.DATED,
                linkKind = LinkKind.ANNOUNCEMENT,
                loan = loan,
                interestFields = emptyList(),
                places = emptyList(),
                regions = emptyList(),
                conditions = emptyMap(),
                sections = emptyList(),
            )
        profiles.save(input, 1, draft)
    }
}
