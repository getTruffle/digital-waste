package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.InterestField

// School, grade and major columns run several values together without separators, so student conditions wait for
// the student profile (D18) and the text analysis rather than being guessed here.
object ScholarshipProfile : SourceProfile {
    override val linkKind = LinkKind.DATASET

    override fun kind(input: ProfileInput) = AnnouncementKind.SCHOLARSHIP

    override fun applicantType(input: ProfileInput) = ApplicantType.INDIVIDUAL

    override fun interestFields(input: ProfileInput) = setOf(InterestField.SCHOLARSHIP)

    override fun places(input: ProfileInput): List<Place> = emptyList()
}
