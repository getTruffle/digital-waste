package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region

object Gov24Profile : SourceProfile {
    private val USER_SEPARATOR = Regex("""\|\|""")
    private val INDIVIDUALS = setOf("개인", "가구")
    private val ORGANIZATIONS = setOf("소상공인", "법인/시설/단체")
    private val LOCAL_AGENCIES = setOf("시군구", "광역시도")
    private const val LOAN_SUPPORT = "융자"
    private const val STARTUP_WORD = "창업"
    private val SCHOLARSHIP_WORDS = listOf("장학", "학자금")
    private val WELFARE_FIELDS = setOf("생활안정", "보건·의료", "문화·환경", "보호·돌봄", "임신·출산")

    // The portal writes 0~120 for "no age limit". Narrower ages lose exceptions the text carries (extra years for
    // military service), so they are left to the text analysis.
    private const val NO_MIN_AGE = 0
    private const val NO_MAX_AGE = 120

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
                setOf(InterestField.WELFARE_CULTURE)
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

    override fun conditions(input: ProfileInput): ExtractedConditions {
        val flags = input.sourceHints["지원조건"] as? Map<*, *> ?: return ExtractedConditions()
        val from = (flags["JA0110"] as? Number)?.toInt()
        val to = (flags["JA0111"] as? Number)?.toInt()
        if (from != NO_MIN_AGE || to != NO_MAX_AGE) return ExtractedConditions()
        val age =
            AgeCondition(
                ConditionStatus.NOT_MENTIONED,
                evidence = "JA0110=$from, JA0111=$to",
                provenance = Provenance.SOURCE,
            )
        return ExtractedConditions(age = age)
    }
}
