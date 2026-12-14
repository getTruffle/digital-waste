package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.InterestField

// Target ages are not mapped: the age-limit flag and the numbers often disagree ("Y" with 15~40, "N" with 0~0), so
// they stay in the hints for the text analysis. The district codes become the places the policy covers.
object YouthCenterProfile : SourceProfile {
    private const val STARTUP = "창업"
    private val COMMA = Regex(",")
    private val FIELDS =
        listOf(
            "취업" to InterestField.YOUTH_JOBS,
            "재직자" to InterestField.YOUTH_JOBS,
            "창업" to InterestField.COMMERCIALIZATION,
            "주택" to InterestField.HOUSING,
            "주거" to InterestField.HOUSING,
            "기숙사" to InterestField.HOUSING,
            "교육" to InterestField.MENTORING_EDUCATION,
            "미래역량" to InterestField.MENTORING_EDUCATION,
            "교육비" to InterestField.SCHOLARSHIP,
            "문화" to InterestField.WELFARE_CULTURE,
            "건강" to InterestField.WELFARE_CULTURE,
            "취약계층" to InterestField.WELFARE_CULTURE,
            "예술인" to InterestField.WELFARE_CULTURE,
            "국제교류" to InterestField.GLOBAL,
        )

    override fun kind(input: ProfileInput) = AnnouncementKind.PUBLIC_SERVICE

    // Youth policies are for young people themselves; a startup policy may instead be for the young founder's
    // company, so it is left to the text.
    override fun applicantType(input: ProfileInput): ApplicantType =
        if (STARTUP in middleClasses(input).joinToString()) ApplicantType.UNKNOWN else ApplicantType.INDIVIDUAL

    override fun interestFields(input: ProfileInput): Set<InterestField> {
        val classes = middleClasses(input)
        return FIELDS.filter { (word, _) -> classes.any { word in it } }.map { it.second }.toSet()
    }

    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(SourceProfiles.hintList(input, "regions"), PlaceBasis.COVERAGE)

    private fun middleClasses(input: ProfileInput): List<String> =
        SourceProfiles.tokens(SourceProfiles.hint(input, "mclsfNm"), COMMA)
}
