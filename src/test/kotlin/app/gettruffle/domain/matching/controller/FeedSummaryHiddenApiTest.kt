package app.gettruffle.domain.matching.controller

import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.support.DEFAULT_NOW
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.asUser
import org.junit.jupiter.api.Test
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.get
import java.time.ZoneOffset
import java.util.UUID

// D16: a source whose AI output is switched off shows no summary and no AI-derived verdict input anywhere.
@TestPropertySource(properties = ["app.announcement.summary-hidden-sources=K_STARTUP"])
class FeedSummaryHiddenApiTest : IntegrationTest() {
    @Test
    fun `요약을 끈 출처는 피드·북마크·판정 상세 어디에도 AI 요약과 분석 근거가 나오지 않는다`() {
        val userId = createUser()
        jdbc.update("update app_user set age_band = 'AGE_30_34' where id = ?", userId)
        val id = createAnnouncement()
        analyse(id)
        createBookmark(userId, id)

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.items[0].announcement.aiSummary.status") { value("hidden") }
            jsonPath("$.items[0].verdict") { value("needs_check") }
        }
        mockMvc.get("/api/v1/me/bookmarks") { with(asUser(userId)) }.andExpect {
            jsonPath("$.items[0].announcement.aiSummary.status") { value("hidden") }
        }
        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.additionalChecks") { isEmpty() }
            jsonPath("$.additionalCheckCount") { value(0) }
            jsonPath("$.reasons[0].evidence") { value(null) }
            jsonPath("$.reasons[1].evidence") { value(null) }
            jsonPath("$.reasons[2].evidence") { value(null) }
            jsonPath("$.announcement.aiSummary.status") { value("hidden") }
        }
    }

    // An analysis that would make the member ineligible and carries a quote and an additional check.
    private fun analyse(announcementId: UUID) {
        val conditions =
            ExtractedConditions(
                age =
                    AgeCondition(
                        ConditionStatus.SPECIFIED,
                        maxAge = 29,
                        evidence = "공고일 기준 만 29세 이하인 자",
                        provenance = Provenance.LLM,
                    ),
                region = RegionCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
                stage = StageCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
                others = listOf(OtherCondition("소득", "중위소득 150% 이하", "중위소득 150% 이하인 자")),
            )
        val at = DEFAULT_NOW.atOffset(ZoneOffset.UTC)
        jdbc.update(
            """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, summary, conditions, flags, model,
                completed_at, created_at, updated_at
            )
            select ?, a.id, a.content_hash, 'v2', 'SUCCEEDED', 1, cast(? as jsonb), cast(? as jsonb),
                '{"truncated":false}'::jsonb, 'test-model', ?, ?, ?
            from announcement a where a.id = ?
            """.trimIndent(),
            UUID.randomUUID(),
            """{"target":"청년","benefit":"지원","documents":[],"newLoan":false,"applicantType":"individual"}""",
            json.writeValueAsString(conditions),
            at,
            at,
            at,
            announcementId,
        )
    }
}
