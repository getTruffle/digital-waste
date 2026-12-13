package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.InterestField

// The area is where the event is held, never who may attend.
object BizinfoEventProfile : SourceProfile {
    private val AREA_SEPARATOR = Regex("@")

    override fun kind(input: ProfileInput) = AnnouncementKind.EVENT

    override fun applicantType(input: ProfileInput) = ApplicantType.UNKNOWN

    override fun interestFields(input: ProfileInput) =
        setOfNotNull(InterestField.EVENT_NETWORK, BizinfoProfile.FIELDS[input.category?.trim()])

    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(
            SourceProfiles.tokens(SourceProfiles.hint(input, "areaNm"), AREA_SEPARATOR),
            PlaceBasis.VENUE,
        )
}
