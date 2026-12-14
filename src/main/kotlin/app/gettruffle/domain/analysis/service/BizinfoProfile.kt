package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField

// Detailed eligibility sits in attachments; only the region tags are mapped, and the AI reads what the summary says.
object BizinfoProfile : SourceProfile {
    private val COMMA = Regex(",")

    // Shared with the event feed, which uses the same field classes.
    val FIELDS =
        mapOf(
            "경영" to InterestField.MENTORING_EDUCATION,
            "금융" to InterestField.LOAN,
            "기술" to InterestField.R_AND_D,
            "인력" to InterestField.HIRING,
            "수출" to InterestField.GLOBAL,
            "내수" to InterestField.MARKET,
            "창업" to InterestField.COMMERCIALIZATION,
        )

    // The start-up/venture target usually admits would-be founders as well as companies.
    private const val STARTUP_TARGET = "창업벤처"
    private val INDIVIDUAL_WORDS = listOf("개인", "예비창업자", "일반인", "청년")

    override fun kind(input: ProfileInput) = AnnouncementKind.SUPPORT_PROGRAM

    override fun applicantType(input: ProfileInput): ApplicantType {
        val targets = SourceProfiles.tokens(SourceProfiles.hint(input, "trgetNm"), COMMA)
        if (targets.isEmpty()) return ApplicantType.UNKNOWN
        val individual = targets.any { target -> target == STARTUP_TARGET || INDIVIDUAL_WORDS.any { it in target } }
        return SourceProfiles.applicant(individual, organization = true)
    }

    override fun interestFields(input: ProfileInput) = setOfNotNull(FIELDS[input.category?.trim()])

    // Hashtags list the provinces an announcement is open to, mixed with other tags; every province means nationwide.
    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(SourceProfiles.tokens(SourceProfiles.hint(input, "hashtags"), COMMA), PlaceBasis.COVERAGE)

    // A local programme (title tagged with its province) rarely restates residence in the summary text; its hashtag
    // provinces stand in when the text sets no region.
    override fun conditions(input: ProfileInput) =
        ExtractedConditions(
            region =
                SourceProfiles.sourceRegion(
                    SourceProfiles.tokens(SourceProfiles.hint(input, "hashtags"), COMMA),
                    "기업마당 지역 태그",
                ),
        )
}
