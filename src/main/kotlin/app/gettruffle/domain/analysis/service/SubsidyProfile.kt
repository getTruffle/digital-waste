package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.InterestField

// Common attributes are beneficiary classification tags and the provinces are where delivering agencies sit; neither
// is an eligibility condition. Most announcements are filed by organisations, which the text analysis decides (D28).
object SubsidyProfile : SourceProfile {
    private val SERVICE_CATEGORY = Regex("""^\d+\.\s*(.+)$""")
    private val FIELDS =
        mapOf(
            "교육 보장 서비스" to InterestField.MENTORING_EDUCATION,
            "고용안정 서비스" to InterestField.YOUTH_JOBS,
            "문화활동 서비스" to InterestField.WELFARE_CULTURE,
            "관광/휴양활동 서비스" to InterestField.WELFARE_CULTURE,
            "사회복지향상 서비스" to InterestField.WELFARE_CULTURE,
            "보건/의료 서비스" to InterestField.WELFARE_CULTURE,
            "산업/에너지지원 서비스" to InterestField.COMMERCIALIZATION,
            "과학기술진흥 서비스" to InterestField.R_AND_D,
        )

    override fun kind(input: ProfileInput) = AnnouncementKind.SUPPORT_PROGRAM

    override fun applicantType(input: ProfileInput) = ApplicantType.UNKNOWN

    override fun interestFields(input: ProfileInput) =
        SourceProfiles
            .hintList(input, "CMMN_ATRB_NM")
            .mapNotNull {
                SERVICE_CATEGORY
                    .matchEntire(it)
                    ?.groupValues
                    ?.get(1)
                    ?.trim()
            }.mapNotNull { FIELDS[it] }
            .toSet()

    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(SourceProfiles.hintList(input, "CTPRVN_NM"), PlaceBasis.AGENCY)
}
