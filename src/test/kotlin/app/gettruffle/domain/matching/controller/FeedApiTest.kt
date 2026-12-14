package app.gettruffle.domain.matching.controller

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.eligibility.service.Eligibility
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.support.DEFAULT_NOW
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.asUser
import org.hamcrest.Matchers.contains
import org.hamcrest.Matchers.containsInAnyOrder
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

class FeedApiTest : IntegrationTest() {
    @Autowired
    private lateinit var analysisProperties: AnalysisProperties

    private val open =
        ExtractedConditions(
            age = AgeCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            region = RegionCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            stage = StageCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
        )
    private val upTo39 =
        AgeCondition(
            ConditionStatus.SPECIFIED,
            maxAge = 39,
            evidence = "공고일 기준 만 39세 이하인 자",
            provenance = Provenance.LLM,
        )
    private val upTo29 =
        AgeCondition(
            ConditionStatus.SPECIFIED,
            maxAge = 29,
            evidence = "공고일 기준 만 29세 이하인 자",
            provenance = Provenance.LLM,
        )

    @Test
    fun `로그인하지 않으면 피드는 401이다`() {
        mockMvc.get("/api/v1/me/feed").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `피드는 모집 중 공고만 불가를 맨 뒤로, 그 앞은 관심 분야 일치·판정·마감 임박 순으로 준다`() {
        val userId = member()
        val eligible = createAnnouncement(title = "지원 가능", applyEndDate = LocalDate.parse("2026-12-31"))
        createAnalysis(eligible, open.copy(age = upTo39))
        val ineligible = createAnnouncement(title = "불가", applyEndDate = LocalDate.parse("2026-12-15"))
        createAnalysis(ineligible, open.copy(age = upTo29))
        val soonest = createAnnouncement(title = "확인 필요 · 마감 임박", applyEndDate = LocalDate.parse("2026-12-20"))
        val interested = createAnnouncement(title = "확인 필요 · 관심 분야", applyEndDate = LocalDate.parse("2026-12-25"))
        profile(interested, interestFields = listOf("loan"))
        createAnnouncement(title = "마감", applyEndDate = LocalDate.parse("2026-12-01"))
        createAnnouncement(title = "예정", applyStartDate = LocalDate.parse("2026-12-20"))

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.totalItems") { value(4) }
            jsonPath(
                "$.items[*].announcement.title",
            ) { value(contains("확인 필요 · 관심 분야", "지원 가능", "확인 필요 · 마감 임박", "불가")) }
            jsonPath("$.items[*].verdict") { value(contains("needs_check", "eligible", "needs_check", "ineligible")) }
            jsonPath("$.items[0].interestMatch") { value(true) }
            jsonPath("$.items[0].additionalCheckCount") { value(0) }
            jsonPath("$.items[0].announcement.attribution.originalUrl") { exists() }
            jsonPath("$.items[0].announcement.notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
            jsonPath("$.items[0].announcement.notices.unofficial") { value(LegalNotices.UNOFFICIAL) }
        }
        mockMvc.get("/api/v1/me/feed?verdict=ineligible") { with(asUser(userId)) }.andExpect {
            jsonPath("$.items[*].announcement.id") { value(contains(ineligible.toString())) }
        }
        mockMvc.get("/api/v1/me/feed?page=1&size=3") { with(asUser(userId)) }.andExpect {
            jsonPath("$.items[*].announcement.id") { value(contains(ineligible.toString())) }
            jsonPath("$.totalPages") { value(2) }
        }
        check(soonest != eligible)
    }

    @Test
    fun `출처가 마감으로 알린 공고는 마감일이 없어도 피드에 나오지 않는다`() {
        val userId = member()
        createAnnouncement(title = "상시", applyEndDate = null, rolling = true)
        val closed = createAnnouncement(title = "상시였다 마감", applyEndDate = null, rolling = true)
        jdbc.update("update announcement set closed_on = ? where id = ?", LocalDate.parse("2026-12-14"), closed)

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.totalItems") { value(1) }
            jsonPath("$.items[0].announcement.title") { value("상시") }
        }
    }

    @Test
    fun `정책 인프라 구축처럼 신청 대상이 아닌 공고는 피드에 나오지 않는다`() {
        val userId = member()
        createAnnouncement(title = "청년 월세 지원", applyEndDate = null, rolling = true)
        val internal = createAnnouncement(title = "청년통계 기반 강화", applyEndDate = null, rolling = true)
        profile(internal, applicable = false)

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.totalItems") { value(1) }
            jsonPath("$.items[0].announcement.title") { value("청년 월세 지원") }
        }
    }

    @Test
    fun `분석이 신청 대상이 아니라고 본 공고는 숨기지 않고 확인 필요로 맨 뒤에 두며 공개 목록에는 그대로 있다`() {
        val userId = member()
        val program = createAnnouncement(title = "청년 월세 지원", applyEndDate = null, rolling = true)
        createAnalysis(program, open)
        val advert = createAnnouncement(title = "AI 챗봇 서비스 홍보", applyEndDate = null, rolling = true)
        createAnalysis(advert, open)
        jdbc.update(
            "update announcement_analysis set summary = summary || '{\"applicable\": false}'::jsonb where announcement_id = ?",
            advert,
        )

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.totalItems") { value(2) }
            jsonPath("$.items[0].announcement.title") { value("청년 월세 지원") }
            jsonPath("$.items[1].announcement.title") { value("AI 챗봇 서비스 홍보") }
            jsonPath("$.items[1].verdict") { value("needs_check") }
        }
        mockMvc.get("/api/v1/me/feed/$advert") { with(asUser(userId)) }.andExpect {
            jsonPath("$.reasons[3].condition") { value("applicant") }
        }
        mockMvc.get("/api/v1/announcements").andExpect { jsonPath("$.totalItems") { value(2) } }
    }

    @Test
    fun `알 수 없는 판정 값이나 범위 밖 페이지 크기는 400이다`() {
        val userId = member()

        mockMvc.get("/api/v1/me/feed?verdict=maybe") { with(asUser(userId)) }.andExpect { status { isBadRequest() } }
        mockMvc.get("/api/v1/me/feed?size=101") { with(asUser(userId)) }.andExpect { status { isBadRequest() } }
        // page × size past Int.MAX_VALUE used to overflow into a negative offset and a 500.
        mockMvc.get("/api/v1/me/feed?page=21474837&size=100") { with(asUser(userId)) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/me/feed?page=10001") { with(asUser(userId)) }.andExpect { status { isBadRequest() } }
        mockMvc.get("/api/v1/me/feed?page=10000&size=100") { with(asUser(userId)) }.andExpect { status { isOk() } }
    }

    @Test
    fun `판정 상세는 조건마다 이유와 근거, 추가 확인 사항, 엔진 버전을 준다`() {
        val userId = member()
        val id = createAnnouncement()
        createAnalysis(
            id,
            open.copy(age = upTo39, others = listOf(OtherCondition("소득", "중위소득 150% 이하", "중위소득 150% 이하인 자"))),
        )

        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            // An income requirement is a core condition the profile cannot confirm (owner decision 2026-12-14).
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[3].condition") { value("requirement") }
            jsonPath("$.reasons[3].message") { value("추가 조건: 소득·재산 조건이 있음 → 본인이 해당하는지 확인 필요") }
            jsonPath("$.reasons[0].condition") { value("age") }
            jsonPath("$.reasons[0].result") { value("match") }
            jsonPath("$.reasons[0].message") { value("나이: 공고 '만 39세 이하' · 회원님 30~34세 → 충족") }
            jsonPath("$.reasons[0].evidence") { value("공고일 기준 만 39세 이하인 자") }
            jsonPath("$.reasons[0].provenance") { value("llm") }
            jsonPath("$.reasons[1].message") { value("지역: 공고 본문에 명시된 제한 없음 → 충족") }
            jsonPath("$.additionalChecks[0].label") { value("소득") }
            jsonPath("$.additionalCheckCount") { value(1) }
            jsonPath("$.engineVersion") { value(Eligibility.VERSION) }
            jsonPath("$.announcement.notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
        }
    }

    @Test
    fun `없는 공고의 판정 상세는 404이고 마감된 공고는 판정을 보여 준다`() {
        val userId = member()
        val closed = createAnnouncement(applyEndDate = LocalDate.parse("2026-12-01"))

        mockMvc.get("/api/v1/me/feed/${UUID.randomUUID()}") { with(asUser(userId)) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("ANNOUNCEMENT_NOT_FOUND") }
        }
        mockMvc.get("/api/v1/me/feed/$closed") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[0].message") { value("나이: 아직 AI 분석 전 → 확인 필요") }
        }
    }

    @Test
    fun `스텁 분석은 판정에 쓰지 않는다`() {
        val userId = member()
        val id = createAnnouncement()
        createAnalysis(id, open.copy(age = upTo29), model = "stub")

        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[0].message") { value("나이: 아직 AI 분석 전 → 확인 필요") }
        }
    }

    @Test
    fun `바뀌기 전 공고의 분석이면 불일치도 확인 필요로 낮춘다`() {
        val userId = member()
        val id = createAnnouncement()
        createAnalysis(id, open.copy(age = upTo29))
        jdbc.update("update announcement set content_hash = ? where id = ?", "1".repeat(64), id)
        jdbc.update(
            """
            insert into announcement_analysis (id, announcement_id, content_hash, prompt_version, status, attempts, flags, created_at, updated_at)
            values (?, ?, ?, ?, 'PENDING', 0, '{}'::jsonb, now(), now())
            """.trimIndent(),
            UUID.randomUUID(),
            id,
            "1".repeat(64),
            // Only a re-analysis the worker will claim (the active prompt version) keeps the earlier analysis in use.
            analysisProperties.promptVersion,
        )

        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[0].message") { value("나이: 공고 '만 29세 이하' · 회원님 30~34세 (바뀌기 전 공고 기준이라 다시 확인) → 확인 필요") }
        }
    }

    @Test
    fun `개요뿐인 출처, 장학금, 사업자·기관 대상 공고는 지원 가능으로 내지 않는다`() {
        val userId = member()
        val bizinfo = createAnnouncement(source = "BIZINFO")
        createAnalysis(bizinfo, open)
        val scholarship = createAnnouncement(source = "KOSAF_SCHOLARSHIP")
        createAnalysis(scholarship, open)
        profile(scholarship, kind = "SCHOLARSHIP")
        val organization = createAnnouncement()
        createAnalysis(organization, open)
        profile(organization, applicantType = "ORGANIZATION")

        listOf(bizinfo, scholarship, organization).forEach { id ->
            mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
                jsonPath("$.verdict") { value("needs_check") }
            }
        }
        mockMvc.get("/api/v1/me/feed/$scholarship") { with(asUser(userId)) }.andExpect {
            jsonPath("$.reasons[3].condition") { value("student") }
        }
        mockMvc.get("/api/v1/me/feed/$organization") { with(asUser(userId)) }.andExpect {
            jsonPath("$.reasons[3].condition") { value("applicant") }
        }
    }

    @Test
    fun `장학금과 행사는 그 관심 분야를 고른 회원의 피드에만 나온다`() {
        val userId = member()
        val scholarship = createAnnouncement(source = "KOSAF_SCHOLARSHIP", title = "장학생 선발")
        profile(scholarship, kind = "SCHOLARSHIP", interestFields = listOf("scholarship"))
        // The portals tag every scholarship with education too.
        val localScholarship = createAnnouncement(source = "GOV24", title = "구 장학금")
        profile(
            localScholarship,
            kind = "PUBLIC_SERVICE",
            interestFields = listOf("mentoring_education", "scholarship"),
        )
        val loanScholarship = createAnnouncement(source = "KOSAF_SCHOLARSHIP", title = "학자금 대출 장학")
        profile(loanScholarship, kind = "SCHOLARSHIP", interestFields = listOf("scholarship", "loan"))
        val event = createAnnouncement(source = "BIZINFO_EVENT", title = "창업 세미나")
        profile(event, kind = "EVENT", interestFields = listOf("loan"))
        // Also about loans, which this member chose: it stays.
        val tuitionLoan = createAnnouncement(source = "GOV24", title = "학자금 대출 이자 지원")
        profile(tuitionLoan, kind = "PUBLIC_SERVICE", interestFields = listOf("scholarship", "loan"))
        val program = createAnnouncement(title = "청년 창업 융자")
        profile(program, interestFields = listOf("loan"))
        // No common format yet: judged by its source.
        createAnnouncement(source = "KOSAF_SCHOLARSHIP", title = "서식본 없는 장학")

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.totalItems") { value(3) }
            jsonPath("$.items[*].announcement.id") {
                value(containsInAnyOrder("$tuitionLoan", "$loanScholarship", "$program"))
            }
        }
        // The public list and the verdict detail are unchanged.
        mockMvc.get("/api/v1/me/feed/$scholarship") { with(asUser(userId)) }.andExpect { status { isOk() } }

        // Education alone does not bring scholarships in.
        jdbc.update(
            "insert into user_interest (id, user_id, interest, created_at, updated_at) values (?, ?, ?, now(), now())",
            UUID.randomUUID(),
            userId,
            "MENTORING_EDUCATION",
        )
        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect { jsonPath("$.totalItems") { value(3) } }

        listOf("SCHOLARSHIP", "EVENT_NETWORK").forEach { interest ->
            jdbc.update(
                "insert into user_interest (id, user_id, interest, created_at, updated_at) values (?, ?, ?, now(), now())",
                UUID.randomUUID(),
                userId,
                interest,
            )
        }
        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.totalItems") { value(7) }
        }
    }

    @Test
    fun `관심 분야가 맞는 공고는 업종 같은 다른 대상 신호가 있어도 관심 없는 공고보다 먼저다`() {
        val userId = member()
        jdbc.update("update app_user set industry = 'IT_SOFTWARE' where id = ?", userId)
        val otherIndustry = createAnnouncement(title = "자동차 부품 기업 융자")
        profile(otherIndustry, interestFields = listOf("loan"))
        val unrelated = createAnnouncement(title = "청년 월세 지원")
        profile(unrelated, interestFields = listOf("housing"))

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            jsonPath("$.items[*].announcement.id") { value(contains("$otherIndustry", "$unrelated")) }
        }
    }

    @Test
    fun `출처 체크 항목만으로는 불가가 되지 않는다`() {
        val userId = member()
        val id = createAnnouncement()
        profile(
            id,
            conditions =
                ExtractedConditions(
                    stage =
                        StageCondition(
                            ConditionStatus.SPECIFIED,
                            listOf(StartupStage.PRE_FOUNDING),
                            "K-Startup 업력 체크 항목: 예비창업자",
                            Provenance.SOURCE,
                        ),
                ),
        )

        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[2].message") { value("창업 단계: 출처 정보만으로는 불가로 보지 않음 → 확인 필요") }
        }
    }

    @Test
    fun `프로필이 비어 있으면 공고가 정한 조건은 확인 필요다`() {
        val userId = createUser()
        val id = createAnnouncement()
        createAnalysis(id, open.copy(age = upTo39))

        mockMvc.get("/api/v1/me/feed/$id") { with(asUser(userId)) }.andExpect {
            jsonPath("$.verdict") { value("needs_check") }
            jsonPath("$.reasons[0].message") { value("나이: 공고 '만 39세 이하' · 프로필에 나이대 없음 → 확인 필요") }
        }
    }

    private fun member(): UUID {
        val userId = createUser()
        jdbc.update(
            "update app_user set age_band = 'AGE_30_34', region = 'SEOUL', startup_stage = 'YEARS_1_TO_3' where id = ?",
            userId,
        )
        jdbc.update(
            "insert into user_interest (id, user_id, interest, created_at, updated_at) values (?, ?, 'LOAN', now(), now())",
            UUID.randomUUID(),
            userId,
        )
        return userId
    }

    @Test
    fun `관심 분야가 같으면 회원 지역에서 열린 공고(전국·같은 시도·지역 없음)가 다른 시도 공고보다 먼저다`() {
        val userId = member()
        val elsewhere = createAnnouncement(title = "부산 · 관심", applyEndDate = LocalDate.parse("2026-12-16"))
        profile(elsewhere, interestFields = listOf("loan"), regions = listOf("busan"))
        val seoul = createAnnouncement(title = "서울 · 관심", applyEndDate = LocalDate.parse("2026-12-30"))
        profile(seoul, interestFields = listOf("loan"), regions = listOf("seoul"))
        val nationwide = createAnnouncement(title = "전국 · 관심", applyEndDate = LocalDate.parse("2026-12-28"))
        profile(nationwide, interestFields = listOf("loan"), regions = listOf("nationwide"))

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.items[*].announcement.title") { value(contains("전국 · 관심", "서울 · 관심", "부산 · 관심")) }
        }
    }

    @Test
    fun `두 출처가 같은 제목으로 올린 공고는 마감이 같거나 한쪽에 없으면 피드에 한 번만 나온다`() {
        val userId = member()
        createAnnouncement(title = "2026년 기업인력애로센터 활용 취업지원", applyEndDate = LocalDate.parse("2026-12-20"))
        createAnnouncement(
            source = "BIZINFO",
            title = "2026년 기업인력애로센터  활용 취업지원",
            applyEndDate = LocalDate.parse("2026-12-20"),
        )
        createAnnouncement(title = "2026년 기업인력애로센터 활용 취업지원", applyEndDate = LocalDate.parse("2026-12-28"))
        // One portal lists the program as rolling, without a deadline: still the same program.
        createAnnouncement(
            source = "SOCIAL_ENTERPRISE",
            title = "2026년 기업인력애로센터 활용 취업지원",
            applyEndDate = null,
            rolling = true,
        )

        mockMvc.get("/api/v1/me/feed") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.totalItems") { value(2) }
        }
    }

    private fun profile(
        announcementId: UUID,
        kind: String = "SUPPORT_PROGRAM",
        applicantType: String = "INDIVIDUAL",
        interestFields: List<String> = emptyList(),
        conditions: ExtractedConditions = ExtractedConditions(),
        regions: List<String> = emptyList(),
        applicable: Boolean = true,
    ) {
        val document =
            json.writeValueAsString(
                mapOf(
                    "schemaVersion" to 2,
                    "places" to emptyList<Any>(),
                    "conditions" to conditions,
                    "sections" to emptyList<Any>(),
                    "applicable" to applicable,
                ),
            )
        jdbc.update(
            """
            insert into announcement_profile (
                id, announcement_id, profile_version, content_hash, kind, applicant_type, period_type, link_kind, loan,
                interest_fields, regions, document, created_at, updated_at
            )
            select ?, a.id, 1, a.content_hash, ?, ?, 'DATED', 'ANNOUNCEMENT', false, ?::varchar[], ?::varchar[], cast(? as jsonb), now(), now()
            from announcement a where a.id = ?
            """.trimIndent(),
            UUID.randomUUID(),
            kind,
            applicantType,
            "{${interestFields.joinToString(",")}}",
            "{${regions.joinToString(",")}}",
            document,
            announcementId,
        )
    }
}
