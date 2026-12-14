package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionCondition

// Target ages (JA0110~JA0111) become a source age condition unless they are the portal's default (0 and 120, no
// limit); the engine uses it only when the text states no age, so exceptions the text carries still win. A local
// agency's own province becomes a source region condition: its services are mostly for its residents even when the
// text does not say so.
object Gov24Profile : SourceProfile {
    private val USER_SEPARATOR = Regex("""\|\|""")
    private val INDIVIDUALS = setOf("개인", "가구")
    private val ORGANIZATIONS = setOf("소상공인", "법인/시설/단체")

    // University students flagged without workers, job seekers or "none of these": a student-only service, read the
    // same way the collection scope reads it.
    private const val STUDENT = "JA0320"
    private val GENERAL_STATUSES = listOf("JA0326", "JA0327", "JA0322")
    private const val DISTRICT_AGENCY = "시군구"
    private const val SUPPORT_CONDITIONS = "지원조건"
    private const val FLAG = "Y"
    private const val MIN_AGE = "JA0110"
    private const val MAX_AGE = "JA0111"
    private const val NO_LIMIT = 120
    private val LOCAL_AGENCIES = setOf(DISTRICT_AGENCY, "광역시도")
    private const val LOAN_SUPPORT = "융자"
    private const val STARTUP_WORD = "창업"
    private val SCHOLARSHIP_WORDS = listOf("장학", "학자금")
    private val WELFARE_FIELDS = setOf("생활안정", "보건·의료", "문화·환경", "보호·돌봄", "임신·출산")

    override fun kind(input: ProfileInput) = AnnouncementKind.PUBLIC_SERVICE

    override fun applicantType(input: ProfileInput): ApplicantType {
        val users = SourceProfiles.tokens(SourceProfiles.hint(input, "사용자구분"), USER_SEPARATOR)
        return SourceProfiles.applicant(users.any { it in INDIVIDUALS }, users.any { it in ORGANIZATIONS })
    }

    override fun interestFields(input: ProfileInput): Set<InterestField> =
        when (input.category?.trim()) {
            "고용·창업" -> {
                setOfNotNull(
                    InterestField.YOUTH_JOBS,
                    InterestField.COMMERCIALIZATION.takeIf {
                        STARTUP_WORD in
                            input.title
                    },
                )
            }

            "주거·자립" -> {
                setOf(InterestField.HOUSING)
            }

            "보육·교육" -> {
                setOfNotNull(
                    InterestField.MENTORING_EDUCATION,
                    InterestField.SCHOLARSHIP.takeIf { SCHOLARSHIP_WORDS.any { it in input.title } },
                )
            }

            in WELFARE_FIELDS -> {
                // Equipment and energy subsidies for businesses sit in the same categories as personal welfare.
                val users = SourceProfiles.tokens(SourceProfiles.hint(input, "사용자구분"), USER_SEPARATOR)
                if (users.any { it in ORGANIZATIONS }) emptySet() else setOf(InterestField.WELFARE_CULTURE)
            }

            else -> {
                emptySet()
            }
        }

    // There is no province field; a local agency's name starts with its province, so that is where it sits.
    override fun places(input: ProfileInput): List<Place> {
        if (SourceProfiles.hint(input, "소관기관유형") !in LOCAL_AGENCIES) return emptyList()
        val region = Region.leading(input.organization) ?: return emptyList()
        return listOf(Place(region.json(), PlaceBasis.AGENCY))
    }

    override fun loan(input: ProfileInput) = SourceProfiles.hint(input, "지원유형")?.contains(LOAN_SUPPORT) == true

    override fun conditions(input: ProfileInput) = ExtractedConditions(age = age(input), region = region(input))

    override fun audience(input: ProfileInput): Set<Audience> {
        val flags = input.sourceHints[SUPPORT_CONDITIONS] as? Map<*, *> ?: return emptySet()
        val student = flags[STUDENT] == FLAG && GENERAL_STATUSES.none { flags[it] == FLAG }
        return if (student) setOf(Audience.SCHOOL) else emptySet()
    }

    private fun region(input: ProfileInput): RegionCondition? {
        val type = SourceProfiles.hint(input, "소관기관유형")
        if (type !in LOCAL_AGENCIES) return null
        val region = Region.leading(input.organization) ?: return null
        return RegionCondition(
            ConditionStatus.SPECIFIED,
            listOf(region),
            subRegionOnly = type == DISTRICT_AGENCY,
            evidence = "보조금24 소관기관($type): ${input.organization}",
            provenance = Provenance.SOURCE,
        )
    }

    // The portal sends ages as JSON numbers; a string is accepted in case that changes.
    private fun number(raw: Any?): Int? =
        when (raw) {
            is Number -> raw.toInt()
            is String -> raw.trim().toIntOrNull()
            else -> null
        }

    private fun age(input: ProfileInput): AgeCondition? {
        val conditions = input.sourceHints[SUPPORT_CONDITIONS] as? Map<*, *> ?: return null
        val min = number(conditions[MIN_AGE])?.takeIf { it in 1 until NO_LIMIT }
        val max = number(conditions[MAX_AGE])?.takeIf { it in 1 until NO_LIMIT }
        if (min == null && max == null) return null
        if (min != null && max != null && min > max) return null
        return AgeCondition(
            ConditionStatus.SPECIFIED,
            minAge = min,
            maxAge = max,
            evidence = "보조금24 지원 대상 나이: ${min ?: ""}~${max ?: ""}세",
            provenance = Provenance.SOURCE,
        )
    }
}
