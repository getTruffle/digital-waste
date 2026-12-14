package app.gettruffle.flow

import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.global.security.SessionCookies
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.xsrf
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.LocalDate
import kotlin.test.assertEquals

// M3's finish line: a stranger signs up through the mail link, fills a profile, gets a judged feed and saved
// announcements, then leaves and takes every row about them along. Only the HTTP API and the session cookie are used.
class SignUpToFeedFlowTest : IntegrationTest() {
    private val open =
        ExtractedConditions(
            age = AgeCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            region = RegionCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            stage = StageCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
        )

    @Test
    fun `가입부터 프로필·피드·판정 상세·북마크를 거쳐 탈퇴하면 회원 행이 하나도 남지 않는다`() {
        val eligible = createAnnouncement(title = "만 39세 이하 지원", applyEndDate = LocalDate.parse("2026-12-31"))
        createAnalysis(eligible, open.copy(age = age(maxAge = 39, evidence = "공고일 기준 만 39세 이하인 자")))
        val ineligible = createAnnouncement(title = "만 29세 이하 지원", applyEndDate = LocalDate.parse("2026-12-20"))
        createAnalysis(ineligible, open.copy(age = age(maxAge = 29, evidence = "공고일 기준 만 29세 이하인 자")))
        val unknown = createAnnouncement(title = "분석 전 공고", applyEndDate = LocalDate.parse("2026-12-25"))

        val session = signUp(EMAIL)

        mockMvc
            .put("/api/v1/me/profile") {
                cookie(session)
                with(xsrf())
                contentType = MediaType.APPLICATION_JSON
                content =
                    """{"ageBand":"age_30_34","region":"seoul","startupStage":"years_1_to_3","interests":["loan"]}"""
            }.andExpect { status { isOk() } }

        mockMvc.get("/api/v1/me/feed") { cookie(session) }.andExpect {
            status { isOk() }
            jsonPath("$.totalItems") { value(3) }
            jsonPath("$.items[*].announcement.id") {
                value(contains(eligible.toString(), unknown.toString(), ineligible.toString()))
            }
            jsonPath("$.items[*].verdict") { value(contains("eligible", "needs_check", "ineligible")) }
        }
        mockMvc.get("/api/v1/me/feed/$ineligible") { cookie(session) }.andExpect {
            jsonPath("$.verdict") { value("ineligible") }
            jsonPath("$.reasons[0].message") { value("나이: 공고 '만 29세 이하' · 회원님 30~34세 → 불일치") }
            jsonPath("$.reasons[0].evidence") { value("공고일 기준 만 29세 이하인 자") }
            jsonPath("$.announcement.notices.aiDisclaimer") { exists() }
        }
        mockMvc
            .put("/api/v1/me/bookmarks/$eligible") {
                cookie(session)
                with(xsrf())
            }.andExpect { status { isNoContent() } }
        mockMvc.get("/api/v1/me/bookmarks") { cookie(session) }.andExpect {
            jsonPath("$.items[0].announcement.id") { value(eligible.toString()) }
        }

        mockMvc
            .delete("/api/v1/me") {
                cookie(session)
                with(xsrf())
            }.andExpect { status { isNoContent() } }

        listOf("app_user", "user_interest", "user_consent", "user_session", "bookmark", "magic_link").forEach { table ->
            assertEquals(0, rows(table), table)
        }
        assertEquals(1, rows("withdrawal_log"))
        mockMvc.get("/api/v1/me/feed") { cookie(session) }.andExpect { status { isUnauthorized() } }
    }

    private fun signUp(address: String): Cookie {
        mockMvc
            .post("/api/v1/auth/magic-links") {
                with(xsrf())
                contentType = MediaType.APPLICATION_JSON
                content = """{"email":"$address"}"""
            }.andExpect { status { isAccepted() } }
        val token = checkNotNull(TOKEN.find(mailer.sentTo(address).single().text)).groupValues[1]
        val response =
            mockMvc
                .post("/api/v1/auth/sign-in") {
                    with(xsrf())
                    contentType = MediaType.APPLICATION_JSON
                    // With the optional mail consent too, so withdrawal is seen to remove that row as well.
                    content = """{"token":"$token","consents":$CONSENTS}"""
                }.andExpect {
                    status { isOk() }
                    jsonPath("$.isNewUser") { value(true) }
                }.andReturn()
                .response
        return checkNotNull(response.getCookie(SessionCookies.NAME))
    }

    private fun age(
        maxAge: Int,
        evidence: String,
    ) = AgeCondition(ConditionStatus.SPECIFIED, maxAge = maxAge, evidence = evidence, provenance = Provenance.LLM)

    private companion object {
        const val EMAIL = "flow@example.com"
        const val CONSENTS =
            """{"ageConfirmed14Plus":true,"termsAgreed":true,"privacyAgreed":true,"notificationMailAgreed":true}"""
        val TOKEN = Regex("token=([A-Za-z0-9_-]+)")
    }
}
