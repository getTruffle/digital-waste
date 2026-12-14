package app.gettruffle.domain.matching.service

import app.gettruffle.domain.analysis.dto.AnalyzedConditions
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.ConditionKey
import app.gettruffle.domain.eligibility.dto.ConditionResult
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.eligibility.dto.Verdict
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EligibilityInputsTest {
    private val inputs = EligibilityInputs(TEST_JSON)
    private val member = ApplicantProfile(AgeBand.AGE_30_34, Region.SEOUL, StartupStage.YEARS_1_TO_3)
    private val hash = "0".repeat(64)
    private val candidate =
        MatchingCandidate(
            UUID.randomUUID(),
            Source.K_STARTUP,
            "2026년 예비창업패키지",
            null,
            hash,
            AnnouncementKind.SUPPORT_PROGRAM,
            ApplicantType.INDIVIDUAL,
            emptyList(),
            null,
            false,
        )
    private val notLimited =
        ExtractedConditions(
            age = AgeCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            region = RegionCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
            stage = StageCondition(ConditionStatus.NOT_MENTIONED, provenance = Provenance.LLM),
        )
    private val upTo29 =
        AnalyzedConditions(
            hash,
            notLimited.copy(
                age =
                    AgeCondition(
                        ConditionStatus.SPECIFIED,
                        maxAge = 29,
                        evidence = "만 29세 이하인 자",
                        provenance = Provenance.LLM,
                    ),
            ),
            truncated = false,
            organizationOnly = false,
        )

    @Test
    fun `지금 공고의 완전한 본문 분석이 명확히 어긋날 때만 불가다`() {
        assertEquals(Verdict.INELIGIBLE, inputs.evaluate(candidate, upTo29, member).verdict)
        assertEquals(Verdict.NEEDS_CHECK, inputs.evaluate(candidate, upTo29.copy(truncated = true), member).verdict)
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate, upTo29.copy(contentHash = "1".repeat(64)), member).verdict,
        )
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate, upTo29.copy(organizationOnly = true), member).verdict,
        )
    }

    @Test
    fun `원문 문장이 맞지 않아 빠진 추가 조건이 있으면 지원 가능이 아니라 확인 필요다`() {
        val clean = AnalyzedConditions(hash, notLimited, truncated = false, organizationOnly = false)

        assertEquals(Verdict.ELIGIBLE, inputs.evaluate(candidate, clean, member).verdict)
        assertEquals(Verdict.NEEDS_CHECK, inputs.evaluate(candidate, clean.copy(othersDropped = true), member).verdict)
    }

    @Test
    fun `바뀌기 전 공고의 분석으로는 지원 가능을 내지 않는다`() {
        val clean = AnalyzedConditions(hash, notLimited, truncated = false, organizationOnly = false)

        assertEquals(Verdict.NEEDS_CHECK, inputs.evaluate(candidate, clean.copy(contentHash = "older"), member).verdict)
    }

    @Test
    fun `AI 요약을 끈 출처는 분석 조건을 판정에 쓰지 않는다`() {
        val result = inputs.evaluate(candidate.copy(summaryHidden = true), upTo29, member)

        assertEquals(Verdict.NEEDS_CHECK, result.verdict)
        assertEquals(null, result.reasons.first().evidence)
    }

    @Test
    fun `개요뿐인 출처의 언급 없음은 충족으로 보지 않는다`() {
        val analyzed = upTo29.copy(conditions = notLimited)

        assertEquals(Verdict.ELIGIBLE, inputs.evaluate(candidate, analyzed, member).verdict)
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate.copy(source = Source.BIZINFO_EVENT), analyzed, member).verdict,
        )
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate.copy(kind = AnnouncementKind.SCHOLARSHIP), analyzed, member).verdict,
        )
        // A scholarship whose common-format copy is not built yet is still held at "check needed".
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate.copy(source = Source.KOSAF_SCHOLARSHIP, kind = null), analyzed, member).verdict,
        )
        assertEquals(
            Verdict.NEEDS_CHECK,
            inputs.evaluate(candidate.copy(applicantType = ApplicantType.ORGANIZATION), analyzed, member).verdict,
        )
    }

    @Test
    fun `저장된 출처 조건을 읽고 깨진 값이면 없는 것으로 본다`() {
        val stored =
            TEST_JSON.writeValueAsString(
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

        val read = inputs.evaluate(candidate.copy(sourceConditions = stored), null, member)
        val broken = inputs.evaluate(candidate.copy(sourceConditions = """{"stage":"""), null, member)

        assertEquals("창업 단계: 출처 정보만으로는 불가로 보지 않음 → 확인 필요", read.reasons[2].message)
        assertEquals("창업 단계: 아직 AI 분석 전 → 확인 필요", broken.reasons[2].message)
    }

    @Test
    fun `군인·신혼부부처럼 특정 집단 대상 공고는 본문에 제한이 없어도 확인 필요다`() {
        val analyzed = AnalyzedConditions(hash, notLimited, truncated = false, organizationOnly = false)

        listOf(
            "군인 금연 지원" to "군인",
            "신혼부부 주택자금(구매,전세) 대출이자 지원" to "신혼부부",
            "신생아 특례 구입·전세대출" to "신생아",
            "해외취업정착지원금" to "해외취업",
        ).forEach { (title, group) ->
            val result = inputs.evaluate(candidate.copy(title = title), analyzed, member)

            assertEquals(Verdict.NEEDS_CHECK, result.verdict, title)
            val reason = result.reasons.single { it.condition == ConditionKey.TARGET_GROUP }
            assertEquals(ConditionResult.UNKNOWN, reason.result)
            assertTrue(group in reason.message, reason.message)
        }
        assertEquals(Verdict.ELIGIBLE, inputs.evaluate(candidate, analyzed, member).verdict)
    }

    @Test
    fun `제목이 장학금인 공고는 출처와 상관없이 학생 조건 확인이 붙는다`() {
        val analyzed = AnalyzedConditions(hash, notLimited, truncated = false, organizationOnly = false)
        val gov24 =
            candidate.copy(source = Source.GOV24, kind = AnnouncementKind.PUBLIC_SERVICE, title = "인문100년장학금")

        val result = inputs.evaluate(gov24, analyzed, member)

        assertEquals(Verdict.NEEDS_CHECK, result.verdict)
        assertEquals(ConditionResult.UNKNOWN, result.reasons.single { it.condition == ConditionKey.STUDENT }.result)
    }

    @Test
    fun `출처가 학력이나 취업 상태를 정해 둔 공고는 대상 확인이 붙는다`() {
        val analyzed = AnalyzedConditions(hash, notLimited, truncated = false, organizationOnly = false)
        val students = candidate.copy(title = "CAMPUS Asia-한중일/AIMS", audience = setOf(Audience.SCHOOL))

        val result = inputs.evaluate(students, analyzed, member)

        assertEquals(Verdict.NEEDS_CHECK, result.verdict)
        assertTrue("학력·재학 조건" in result.reasons.single { it.condition == ConditionKey.TARGET_GROUP }.message)
        val both =
            inputs.evaluate(
                candidate.copy(title = "경계선지능청년지원", audience = setOf(Audience.EMPLOYMENT)),
                analyzed,
                member,
            )
        assertTrue("경계선" in both.reasons.single { it.condition == ConditionKey.TARGET_GROUP }.message)
        assertTrue("취업 상태 조건" in both.reasons.single { it.condition == ConditionKey.TARGET_GROUP }.message)
    }
}
