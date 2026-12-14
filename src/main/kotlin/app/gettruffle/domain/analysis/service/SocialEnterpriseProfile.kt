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

object SocialEnterpriseProfile : SourceProfile {
    private val COMMA = Regex(",")
    private val EVENT_CLASSES = setOf("행사/네트워크", "교육")

    // Social ventures can be founded by individuals; the other targets are organisation types.
    private const val SOCIAL_VENTURE = "소셜벤처"
    private const val OTHER_TARGET = "기타"
    private val FIELDS =
        mapOf(
            "사업화" to InterestField.COMMERCIALIZATION,
            "창업" to InterestField.COMMERCIALIZATION,
            "판로" to InterestField.MARKET,
            "시설/공간" to InterestField.FACILITY_INCUBATION,
            "전용사무공간" to InterestField.FACILITY_INCUBATION,
            "교육" to InterestField.MENTORING_EDUCATION,
            "멘토링/컨설팅" to InterestField.MENTORING_EDUCATION,
            "행사/네트워크" to InterestField.EVENT_NETWORK,
            "인력/채용" to InterestField.HIRING,
            "자금조달" to InterestField.LOAN,
            "기술개발(R&D)" to InterestField.R_AND_D,
            "해외진출" to InterestField.GLOBAL,
        )

    override fun kind(input: ProfileInput): AnnouncementKind {
        val classes = classes(input)
        return if (classes.isNotEmpty() &&
            EVENT_CLASSES.containsAll(classes)
        ) {
            AnnouncementKind.EVENT
        } else {
            AnnouncementKind.SUPPORT_PROGRAM
        }
    }

    override fun applicantType(input: ProfileInput): ApplicantType {
        val targets =
            SourceProfiles.tokens(SourceProfiles.hint(input, "pbancTrgtCdNm"), COMMA).filter {
                it !=
                    OTHER_TARGET
            }
        if (targets.isEmpty()) return ApplicantType.UNKNOWN
        return SourceProfiles.applicant(SOCIAL_VENTURE in targets, organization = true)
    }

    override fun interestFields(input: ProfileInput) = classes(input).mapNotNull { FIELDS[it] }.toSet()

    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(
            SourceProfiles.tokens(SourceProfiles.hint(input, "sprtRgnNm"), COMMA),
            PlaceBasis.COVERAGE,
        )

    // The support region becomes a source region condition, so a program for one province does not read as open to
    // every member when the text says nothing; outsiders get "check needed", never "ineligible".
    override fun conditions(input: ProfileInput): ExtractedConditions {
        val names = SourceProfiles.tokens(SourceProfiles.hint(input, "sprtRgnNm"), COMMA)
        val regions = names.mapNotNull { Region.parse(it) }.distinct()
        if (Region.NATIONWIDE in names || regions.isEmpty() || regions.size == Region.entries.size) {
            return ExtractedConditions()
        }
        return ExtractedConditions(
            region =
                RegionCondition(
                    ConditionStatus.SPECIFIED,
                    regions,
                    evidence = "사회적기업진흥원 지원 지역: ${names.joinToString(", ")}",
                    provenance = Provenance.SOURCE,
                ),
        )
    }

    private fun classes(input: ProfileInput) = SourceProfiles.tokens(SourceProfiles.hint(input, "bizClsfCdNm"), COMMA)
}
