package app.gettruffle.domain.matching.service

import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.Industry
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.SchoolLevel
import app.gettruffle.domain.eligibility.dto.StartupStage
import org.junit.jupiter.api.Test
import java.util.UUID
import kotlin.test.assertEquals

class MemberFitTest {
    private val unemployed = OtherCondition("취업 상태", "미취업 청년", null, OtherCategory.EMPLOYMENT)
    private val soldier = OtherCondition("대상", "군 복무 중인 병", null, OtherCategory.MILITARY)
    private val income = OtherCondition("소득", "중위소득 150% 이하", null, OtherCategory.INCOME)

    @Test
    fun `회원이 답한 상태로 확인되는 핵심 조건은 빠지고 소득처럼 받지 않는 조건은 남는다`() {
        val seeker = ApplicantProfile(statuses = setOf(MemberStatus.JOB_SEEKING))

        assertEquals(
            listOf(OtherCategory.MILITARY, OtherCategory.INCOME),
            MemberFit.unmet(listOf(unemployed, soldier, income), seeker),
        )
        assertEquals(
            listOf(OtherCategory.EMPLOYMENT, OtherCategory.MILITARY, OtherCategory.INCOME),
            MemberFit.unmet(listOf(unemployed, soldier, income), ApplicantProfile()),
        )
        val owner = ApplicantProfile(stage = StartupStage.YEARS_1_TO_3)
        assertEquals(
            emptyList(),
            MemberFit.unmet(listOf(OtherCondition("사업자", "사업자 등록", null, OtherCategory.BUSINESS)), owner),
        )
    }

    @Test
    fun `다른 학교급 장학금, 다른 업종, 창업 계획 없음의 창업 공고는 순서를 뒤로 미는 신호다`() {
        val highSchooler = ApplicantProfile(schoolLevel = SchoolLevel.HIGH_SCHOOL)
        assertEquals(
            1,
            MemberFit.penalty(candidate("대학장학생", Source.KOSAF_SCHOLARSHIP, "u:재단|대학장학생"), null, highSchooler),
        )
        assertEquals(0, MemberFit.penalty(candidate("장학생", Source.KOSAF_SCHOLARSHIP, "h:재단|장학생"), null, highSchooler))

        val itFounder = ApplicantProfile(industry = Industry.IT_SOFTWARE)
        assertEquals(1, MemberFit.penalty(candidate("2027 서울패션위크 참가기업 모집"), null, itFounder))
        assertEquals(0, MemberFit.penalty(candidate("AI 데이터 바우처 지원"), null, itFounder))
        assertEquals(0, MemberFit.penalty(candidate("청년 월세 지원"), null, itFounder))

        val noPlan = ApplicantProfile(stage = StartupStage.NONE)
        assertEquals(1, MemberFit.penalty(candidate("창업센터 입주기업 모집", Source.K_STARTUP), null, noPlan))
        assertEquals(0, MemberFit.penalty(candidate("청년 월세 지원", Source.GOV24), null, noPlan))
    }

    private fun candidate(
        title: String,
        source: Source = Source.BIZINFO,
        externalId: String = "1",
    ) = MatchingCandidate(
        id = UUID.randomUUID(),
        source = source,
        title = title,
        applyEndDate = null,
        contentHash = "0".repeat(64),
        kind = null,
        applicantType = null,
        interestFields = emptyList(),
        sourceConditions = null,
        summaryHidden = false,
        externalId = externalId,
    )
}
