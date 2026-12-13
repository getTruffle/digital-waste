package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Region

// The bracketed tag leading the title is the area the event is listed for. The venue is where it is held, never who
// may attend, so it is shown but never filtered on.
object BizinfoEventProfile : SourceProfile {
    private val AREA_SEPARATOR = Regex("@")
    private val TITLE_TAG = Regex("^\\s*\\[([^\\]]+)]")
    private val TAG_SEPARATOR = Regex("[ㆍ·,]")

    override fun kind(input: ProfileInput) = AnnouncementKind.EVENT

    override fun applicantType(input: ProfileInput) = ApplicantType.UNKNOWN

    override fun interestFields(input: ProfileInput) =
        setOfNotNull(InterestField.EVENT_NETWORK, BizinfoProfile.FIELDS[input.category?.trim()])

    override fun places(input: ProfileInput): List<Place> =
        listedFor(input) +
            SourceProfiles.places(
                SourceProfiles.tokens(SourceProfiles.hint(input, "areaNm"), AREA_SEPARATOR),
                PlaceBasis.VENUE,
            )

    // A tag with any part that is not a province gives no area, so the event lists under every region.
    private fun listedFor(input: ProfileInput): List<Place> {
        val tag = TITLE_TAG.find(input.title)?.groupValues?.get(1) ?: return emptyList()
        val names = SourceProfiles.tokens(tag, TAG_SEPARATOR)
        if (names.any { it != Region.NATIONWIDE && Region.parse(it) == null }) return emptyList()
        return SourceProfiles.places(names, PlaceBasis.COVERAGE)
    }
}
