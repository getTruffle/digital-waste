package app.gettruffle.domain.matching.service

import app.gettruffle.domain.analysis.dto.AnalyzedConditions
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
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
        val registered = OtherCondition("사업자", "사업자 등록", null, OtherCategory.BUSINESS)
        val owner = ApplicantProfile(statuses = setOf(MemberStatus.BUSINESS_OWNER))
        assertEquals(emptyList(), MemberFit.unmet(listOf(registered), owner))
        // A founding stage alone does not settle it, so members who skipped the new answers see no change.
        val stageOnly = ApplicantProfile(stage = StartupStage.YEARS_1_TO_3)
        assertEquals(listOf(OtherCategory.BUSINESS), MemberFit.unmet(listOf(registered), stageOnly))
    }

    @Test
    fun `반대 방향이거나 프로필에 없는 세부가 붙은 조건은 상태가 같아도 지우지 않는다`() {
        val everyone =
            ApplicantProfile(
                stage = StartupStage.YEARS_1_TO_3,
                statuses = MemberStatus.entries.toSet(),
                schoolLevel = SchoolLevel.HIGH_SCHOOL,
            )
        val kept =
            listOf(
                OtherCondition("병역", "병역필 또는 병역면제자", null, OtherCategory.MILITARY),
                OtherCondition("대상", "제대군인", null, OtherCategory.MILITARY),
                OtherCondition("고용보험", "고용보험 미가입자", null, OtherCategory.EMPLOYMENT),
                OtherCondition("재직", "현재 회사에 재직 중인 자 불가", null, OtherCategory.EMPLOYMENT),
                OtherCondition("재직", "중소·중견기업에 재직 중인 근로자", null, OtherCategory.EMPLOYMENT),
                OtherCondition("재학", "고등교육법에 따른 대학 재학생", null, OtherCategory.STUDENT),
                OtherCondition("재학", "휴학생 제외", null, OtherCategory.STUDENT),
                OtherCondition("학생", "재학생", null, OtherCategory.STUDENT),
                OtherCondition("매출", "연 매출 10억원 이하 사업자", null, OtherCategory.BUSINESS),
                OtherCondition("규모", "상시근로자 5인 미만", null, OtherCategory.BUSINESS),
            )

        assertEquals(kept.size, MemberFit.unmet(kept, everyone).size)
        // The matching, plain forms do settle.
        val plain =
            listOf(
                OtherCondition("대상", "군 복무 중인 병", null, OtherCategory.MILITARY),
                OtherCondition("재학", "고등학교 재학생", null, OtherCategory.STUDENT),
            )
        assertEquals(emptyList(), MemberFit.unmet(plain, everyone))
    }

    @Test
    fun `서로 어긋나는 답이나 다른 상태를 뜻하는 조건은 상태가 같아도 지우지 않는다`() {
        val employedSeeker = ApplicantProfile(statuses = setOf(MemberStatus.EMPLOYED, MemberStatus.JOB_SEEKING))
        assertEquals(listOf(OtherCategory.EMPLOYMENT), MemberFit.unmet(listOf(unemployed), employedSeeker))
        val ownerSeeker = ApplicantProfile(statuses = setOf(MemberStatus.BUSINESS_OWNER, MemberStatus.JOB_SEEKING))
        assertEquals(listOf(OtherCategory.EMPLOYMENT), MemberFit.unmet(listOf(unemployed), ownerSeeker))

        val seeker = ApplicantProfile(statuses = setOf(MemberStatus.JOB_SEEKING))
        val discouraged = OtherCondition("취업 상태", "구직단념 청년", null, OtherCategory.EMPLOYMENT)
        assertEquals(listOf(OtherCategory.EMPLOYMENT), MemberFit.unmet(listOf(discouraged), seeker))

        val owner = ApplicantProfile(statuses = setOf(MemberStatus.BUSINESS_OWNER))
        val beforeRegistering = OtherCondition("사업자", "사업자 등록 전인 자", null, OtherCategory.BUSINESS)
        val closed = OtherCondition("사업자", "폐업한 사업자", null, OtherCategory.BUSINESS)
        assertEquals(2, MemberFit.unmet(listOf(beforeRegistering, closed), owner).size)

        val thirdYear =
            ApplicantProfile(statuses = setOf(MemberStatus.STUDENT), schoolLevel = SchoolLevel.UNIVERSITY)
        val freshman = OtherCondition("재학", "대학 신입생", null, OtherCategory.STUDENT)
        assertEquals(listOf(OtherCategory.STUDENT), MemberFit.unmet(listOf(freshman), thirdYear))
        // A job seeker with no answer against it still settles "unemployed".
        assertEquals(emptyList(), MemberFit.unmet(listOf(unemployed), seeker))
        // Moving one's resident registration is not "before registering a business".
        val movedIn = OtherCondition("재학", "주민등록 전입 후 대학에 재학 중인 학생", null, OtherCategory.STUDENT)
        assertEquals(emptyList(), MemberFit.unmet(listOf(movedIn), thirdYear))
        // A limit on those already receiving benefits is not settled by being a job seeker.
        val limited =
            OtherCondition("취업 상태", "실업급여 수급 중인 자는 참여 제한", null, OtherCategory.EMPLOYMENT)
        assertEquals(listOf(OtherCategory.EMPLOYMENT), MemberFit.unmet(listOf(limited), seeker))
        // Nor is it a sign that an employed member is someone else.
        val employed = ApplicantProfile(statuses = setOf(MemberStatus.EMPLOYED))
        assertEquals(0, MemberFit.penalty(candidate("청년 면접비 지원"), analyzed(limited), employed))
        val unemployedOnly = OtherCondition("취업 상태", "미취업 청년(재직자 제외)", null, OtherCategory.EMPLOYMENT)
        assertEquals(1, MemberFit.penalty(candidate("청년 면접비 지원"), analyzed(unemployedOnly), employed))
    }

    @Test
    fun `구직 중인 회원에게 구직단념 청년 공고는 뒤로 미는 신호다`() {
        val seeker = ApplicantProfile(statuses = setOf(MemberStatus.JOB_SEEKING))
        val discouraged = OtherCondition("취업 상태", "구직단념 청년", "구직단념 청년", OtherCategory.EMPLOYMENT)
        val unemployedOnly = OtherCondition("취업 상태", "미취업 청년", "미취업 청년", OtherCategory.EMPLOYMENT)

        assertEquals(1, MemberFit.penalty(candidate("청년 도전 지원"), analyzed(discouraged), seeker))
        assertEquals(0, MemberFit.penalty(candidate("청년 도전 지원"), analyzed(unemployedOnly), seeker))
    }

    @Test
    fun `가구·환경·소재는 업종 뜻일 때만 업종 신호다`() {
        val itMember = ApplicantProfile(industry = Industry.IT_SOFTWARE)
        listOf("1인가구 월세 지원", "다자녀 가구 교육비", "보행환경 개선 공모", "서울 소재 대학생 장학금").forEach {
            assertEquals(0, MemberFit.penalty(candidate(it), null, itMember), it)
        }
        listOf("가구산업 박람회 참가 지원", "친환경 기술 사업화", "첨단소재 부품 개발").forEach {
            assertEquals(1, MemberFit.penalty(candidate(it), null, itMember), it)
        }
    }

    private fun analyzed(vararg others: OtherCondition) =
        AnalyzedConditions(
            "hash",
            ExtractedConditions(null, null, null, others.toList()),
            truncated = false,
            organizationOnly = false,
        )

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

    @Test
    fun `특정 집단 공고, 다른 업종 전시회, 고등학생에게 박사 장학금은 뒤로 미는 신호다`() {
        val member = ApplicantProfile(statuses = setOf(MemberStatus.EMPLOYED), industry = Industry.TOURISM)
        assertEquals(1, MemberFit.penalty(candidate("군인 금연 지원"), null, member))
        assertEquals(1, MemberFit.penalty(candidate("Startup Korea Special Visa"), null, member))
        assertEquals(1, MemberFit.penalty(candidate("상하이 미용 전시회 한국관 참가기업 모집"), null, member))
        assertEquals(1, MemberFit.penalty(candidate("두바이 가구 수출컨소시엄"), null, member))
        assertEquals(1, MemberFit.penalty(candidate("스포츠산업 창업 프로그램"), null, member))
        assertEquals(0, MemberFit.penalty(candidate("제주 관광 스타트업 지원"), null, member))

        val highSchooler = ApplicantProfile(schoolLevel = SchoolLevel.HIGH_SCHOOL)
        assertEquals(
            1,
            MemberFit.penalty(candidate("해외박사 장학생", Source.KOSAF_SCHOLARSHIP, "o:재단|해외박사 장학생"), null, highSchooler),
        )
        assertEquals(1, MemberFit.penalty(candidate("포스트닥 장학 프로그램"), null, highSchooler))
        val universityOnly = candidate("글로벌 현장학습", Source.GOV24).copy(audience = setOf(Audience.SCHOOL))
        assertEquals(1, MemberFit.penalty(universityOnly, null, highSchooler))
    }

    @Test
    fun `사업을 하지 않는 회원에게 기업·기관만 신청하는 공고는 뒤로 미는 신호다`() {
        val organizations = candidate("중소기업 ESG 컨설팅 지원").copy(applicantType = ApplicantType.ORGANIZATION)

        assertEquals(1, MemberFit.penalty(organizations, null, ApplicantProfile(stage = StartupStage.PRE_FOUNDING)))
        assertEquals(
            1,
            MemberFit.penalty(organizations, null, ApplicantProfile(statuses = setOf(MemberStatus.JOB_SEEKING))),
        )
        assertEquals(0, MemberFit.penalty(organizations, null, ApplicantProfile(stage = StartupStage.YEARS_3_TO_7)))
        assertEquals(
            0,
            MemberFit.penalty(organizations, null, ApplicantProfile(statuses = setOf(MemberStatus.BUSINESS_OWNER))),
        )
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
