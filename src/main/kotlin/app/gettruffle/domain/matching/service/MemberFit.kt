package app.gettruffle.domain.matching.service

import app.gettruffle.domain.analysis.dto.AnalyzedConditions
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.Industry
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.OtherCategory
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.SchoolLevel
import app.gettruffle.domain.eligibility.dto.StartupStage

// What a member told us beyond age, province and stage (status, school level, industry). It settles core requirements
// those answers confirm and counts signs that an announcement is meant for someone else, to order the feed. Word
// matching is never proof, so it never makes anything ineligible. Changing what unmet settles changes verdicts: bump
// Eligibility.VERSION with it.
object MemberFit {
    private val SEEKING = Regex("미취업|구직|실업|취업\\s*준비|구직\\s*단념")

    // Given up looking (or NEET) is a different state from looking, so a job seeker does not settle it.
    private val DISCOURAGED = Regex("구직\\s*단념|니트|NEET|쉬었음")
    private val WORKING = Regex("재직|근로자|직장인")
    private val SERVING = Regex("복무\\s*중|현역|장병|군인")
    private val REGISTERED = Regex("사업자\\s*등록|사업\\s*운영|사업자")
    private val GRADUATE_WORDS = Regex("대학원|박사|석사|포스트닥|박사후")
    private val HIGH_SCHOOL_WORDS = Regex("고등학|고교")
    private val UNIVERSITY_WORDS = Regex("대학(?!원)")

    // An answer only settles a requirement that asks for exactly that status. Any word that turns it around (excluded,
    // not enrolled, exempt, discharged) or narrows it to something the profile does not hold (size, sales, tenure,
    // field) leaves it to the member to check.
    private val TURNED =
        Regex("제외|제한|불가|미가입|미등록|(?<!주민)등록\\s*전|아닌|않은|없는|면제|병역필|필한|마친|제대|전역|졸업|휴학|폐업|휴업|이전|외에")
    private val NARROWED =
        Regex(
            "매출|상시\\s*근로자|업종|규모|법인|소상공인|중소|중견|정규직|기간제|개월|년\\s*이상|이내|전공|학년|학과|특성화|업력|수급|" +
                "신입생|신규\\s*입학",
        )
    private val BENEFIT_LIMIT = Regex("제한|수급")
    private val STARTUP_FIELDS = setOf("commercialization", "facility_incubation", "r_and_d")

    // Title words that tie a programme to an industry; an empty match says nothing. Furniture, materials and the
    // environment count only in their industry senses, not as a household, a location or a street environment.
    private val INDUSTRY_WORDS =
        mapOf(
            Industry.MANUFACTURING to
                Regex(
                    "제조|기계|금형|부품|뿌리산업|공장|인테리어|반도체|석유화학|조선|자동차|금속|" +
                        "신소재|첨단\\s*소재|소재\\s*산업|목가구|가구\\s*(?:산업|제조|업체|기업|디자인|공예|박람회|전시|수출)",
                ),
            Industry.IT_SOFTWARE to Regex("SW|소프트웨어|인공지능|AI|데이터|ICT|디지털|플랫폼|앱|사이버보안|클라우드"),
            Industry.FOOD to Regex("식품|외식|음식|푸드|급식"),
            Industry.TOURISM to Regex("관광|여행|숙박|마이스|MICE"),
            Industry.AGRICULTURE to Regex("농업|농가|농촌|어업|어촌|수산|축산|임업|임산물|농지|귀농|귀어"),
            Industry.CONTENT to Regex("콘텐츠|게임|웹툰|영상|방송|음악|공연|출판|캐릭터"),
            Industry.COMMERCE to Regex("유통|커머스|쇼핑|상점가|전통시장|입점"),
            Industry.BIO_HEALTH to Regex("바이오|의료|헬스|제약|의약|화장품|헬스케어"),
            Industry.ENERGY_ENVIRONMENT to
                Regex("에너지|친환경|환경\\s*(?:산업|기술|기업|오염|규제)|탄소|ESG|수소|재생|기후|자원순환|석유|광물|자원개발"),
            Industry.FASHION_BEAUTY to Regex("패션|뷰티|의류|섬유|봉제|미용|헤어|네일|화장품"),
            // Fields no member industry names (sports): still a sign the programme is for someone else.
            Industry.OTHER to Regex("스포츠|체육|레저"),
        )

    // Groups a member is unlikely to be in by default and cannot tell us about. Shared with EligibilityInputs, which
    // makes them a check; here they only move an announcement down.
    val TARGET_GROUP =
        Regex(
            "전역예정|군인|장병|신혼부부|예비부부|외국인|귀화|북한이탈|탈북|장애인|다문화|한부모|조손|" +
                "자립준비|보호종료|가정위탁|임산부|난임|신생아|국가유공|보훈|가족돌봄|경계선|해외취업|비자|(?i:visa)",
        )
    private val GROUP_KINDS = setOf(OtherCategory.SPECIAL_GROUP, OtherCategory.FARMING)
    private val WORKING_STATUSES = setOf(MemberStatus.EMPLOYED, MemberStatus.BUSINESS_OWNER)

    // Core requirements the member's answers do not settle; these keep a verdict at "check needed".
    fun unmet(
        others: List<OtherCondition>,
        profile: ApplicantProfile,
    ): List<OtherCategory> =
        others
            .filter { it.resolvedCategory() != OtherCategory.OTHER && !met(it, profile) }
            .map { it.resolvedCategory() }

    // Signs, among what the member answered, that the announcement is for someone else. Lower comes first in a feed.
    fun penalty(
        candidate: MatchingCandidate,
        analyzed: AnalyzedConditions?,
        profile: ApplicantProfile,
    ): Int {
        val others = analyzed?.conditions?.others.orEmpty()
        val statusConflicts = if (profile.statuses.isEmpty()) 0 else others.count { conflicts(it, profile) }
        val school = profile.schoolLevel?.let { level -> schoolLevel(candidate)?.let { it != level } } == true
        val industry =
            profile.industry?.takeIf { it != Industry.OTHER }?.let { mine ->
                industries(candidate.title).let { it.isNotEmpty() && mine !in it }
            } == true
        val notFounding = profile.stage == StartupStage.NONE && forFounders(candidate, analyzed)
        // A group the member did not say they belong to (soldiers, farmers, care leavers) is probably someone else's.
        val group =
            TARGET_GROUP.containsMatchIn(candidate.title) ||
                others.any { it.resolvedCategory() in GROUP_KINDS } ||
                (
                    MemberStatus.MILITARY !in profile.statuses &&
                        others.any { it.resolvedCategory() == OtherCategory.MILITARY }
                )
        // Only businesses or bodies file it, and the member runs none.
        val forOrganizations =
            MemberStatus.BUSINESS_OWNER !in profile.statuses && profile.stage !in StartupStage.FOUNDED &&
                (candidate.applicantType == ApplicantType.ORGANIZATION || analyzed?.organizationOnly == true)
        return statusConflicts + listOf(school, industry, notFounding, group, forOrganizations).count { it }
    }

    fun industries(title: String): Set<Industry> = INDUSTRY_WORDS.filterValues { it.containsMatchIn(title) }.keys

    private fun met(
        other: OtherCondition,
        profile: ApplicantProfile,
    ): Boolean {
        val text = "${other.label} ${other.description}"
        val statuses = profile.statuses
        if (TURNED.containsMatchIn(text) || NARROWED.containsMatchIn(text)) return false
        return when (other.resolvedCategory()) {
            OtherCategory.MILITARY -> {
                SERVING.containsMatchIn(text) && MemberStatus.MILITARY in statuses
            }

            // A job seeker settles "unemployed" only without an answer that says otherwise (employed, running a business).
            OtherCategory.EMPLOYMENT -> {
                (
                    SEEKING.containsMatchIn(text) && !DISCOURAGED.containsMatchIn(text) &&
                        MemberStatus.JOB_SEEKING in statuses && statuses.none { it in WORKING_STATUSES }
                ) ||
                    (WORKING.containsMatchIn(text) && MemberStatus.EMPLOYED in statuses)
            }

            // Only a stated school level the member shares; "a student" alone may still mean another level or year.
            OtherCategory.STUDENT -> {
                MemberStatus.STUDENT in statuses && level(text)?.let { it == profile.schoolLevel } == true
            }

            // Only a member who said they run a business, for a requirement that is just being registered.
            OtherCategory.BUSINESS -> {
                REGISTERED.containsMatchIn(text) && MemberStatus.BUSINESS_OWNER in statuses
            }

            else -> {
                false
            }
        }
    }

    private fun conflicts(
        other: OtherCondition,
        profile: ApplicantProfile,
    ): Boolean {
        val text = "${other.label} ${other.description}"
        val statuses = profile.statuses
        return when (other.resolvedCategory()) {
            OtherCategory.MILITARY -> {
                MemberStatus.MILITARY !in statuses
            }

            // Given up looking is not looking: a job seeker is someone else too.
            // A limit on benefit recipients is about benefits, not about working: no sign either way. An exclusion of the
            // employed ("unemployed, the employed excluded") still is one for an employed member.
            OtherCategory.EMPLOYMENT -> {
                !BENEFIT_LIMIT.containsMatchIn(text) &&
                    (
                        (
                            SEEKING.containsMatchIn(text) &&
                                (
                                    MemberStatus.JOB_SEEKING !in statuses || statuses.any { it in WORKING_STATUSES } ||
                                        DISCOURAGED.containsMatchIn(text)
                                )
                        ) ||
                            (WORKING.containsMatchIn(text) && MemberStatus.EMPLOYED !in statuses)
                    )
            }

            OtherCategory.STUDENT -> {
                MemberStatus.STUDENT !in statuses
            }

            OtherCategory.BUSINESS -> {
                MemberStatus.BUSINESS_OWNER !in statuses && profile.stage !in StartupStage.FOUNDED
            }

            else -> {
                false
            }
        }
    }

    // Scholarship sets name their school level in the id; other titles may say it in words.
    private fun schoolLevel(candidate: MatchingCandidate): SchoolLevel? =
        when {
            candidate.source == Source.KOSAF_SCHOLARSHIP &&
                candidate.externalId.startsWith(Source.SCHOLARSHIP_UNIVERSITY_PREFIX) -> {
                SchoolLevel.UNIVERSITY
            }

            candidate.source == Source.KOSAF_SCHOLARSHIP &&
                candidate.externalId.startsWith(Source.SCHOLARSHIP_HIGH_SCHOOL_PREFIX) -> {
                SchoolLevel.HIGH_SCHOOL
            }

            // Study abroad is for university students and graduates; the title tells which, else it is university.
            candidate.source == Source.KOSAF_SCHOLARSHIP &&
                candidate.externalId.startsWith(Source.SCHOLARSHIP_OVERSEAS_PREFIX) -> {
                level(candidate.title)?.takeIf { it != SchoolLevel.HIGH_SCHOOL } ?: SchoolLevel.UNIVERSITY
            }

            // Gov24 marks its university-only services (JA0320 alone) as a school audience.
            candidate.source == Source.GOV24 && Audience.SCHOOL in candidate.audience -> {
                level(candidate.title) ?: SchoolLevel.UNIVERSITY
            }

            else -> {
                level(candidate.title)
            }
        }

    private fun level(text: String): SchoolLevel? =
        when {
            GRADUATE_WORDS.containsMatchIn(text) -> SchoolLevel.GRADUATE
            HIGH_SCHOOL_WORDS.containsMatchIn(text) -> SchoolLevel.HIGH_SCHOOL
            UNIVERSITY_WORDS.containsMatchIn(text) -> SchoolLevel.UNIVERSITY
            else -> null
        }

    private fun forFounders(
        candidate: MatchingCandidate,
        analyzed: AnalyzedConditions?,
    ): Boolean =
        candidate.source == Source.K_STARTUP ||
            candidate.interestFields.any { it in STARTUP_FIELDS } ||
            analyzed?.conditions?.stage?.status == ConditionStatus.SPECIFIED
}
