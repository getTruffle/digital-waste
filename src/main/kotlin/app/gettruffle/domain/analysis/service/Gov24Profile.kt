package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionCondition

// Target ages (JA0110~JA0111) are not mapped: 0~120 is the portal's default rather than a statement, and narrower
// ages lose exceptions the text carries. They stay in the hints for the text analysis. A local agency's own province
// becomes a source region condition: its services are mostly for its residents even when the text does not say so.
object Gov24Profile : SourceProfile {
    private val USER_SEPARATOR = Regex("""\|\|""")
    private val INDIVIDUALS = setOf("개인", "가구")
    private val ORGANIZATIONS = setOf("소상공인", "법인/시설/단체")
    private const val DISTRICT_AGENCY = "시군구"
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
        val type = SourceProfiles.hint(input, "소관기관유형")
        if (type !in LOCAL_AGENCIES) return ExtractedConditions()
        val region = Region.leading(input.organization) ?: return ExtractedConditions()
        return ExtractedConditions(
            region =
                RegionCondition(
                    ConditionStatus.SPECIFIED,
                    listOf(region),
                    subRegionOnly = type == DISTRICT_AGENCY,
                    evidence = "보조금24 소관기관($type): ${input.organization}",
                    provenance = Provenance.SOURCE,
                ),
        )
    }
}
