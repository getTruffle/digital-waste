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

// Target ages become a source age condition from the numbers alone: the age-limit flag often disagrees with them
// ("Y" with 15~40), and the engine uses a source age only when the text states none, so a wrong pair can at worst make
// a policy a check. The district codes become the places the policy covers and a source
// region condition, so a policy whose text names no region does not read as open to every province.
object YouthCenterProfile : SourceProfile {
    private const val STARTUP = "창업"
    private val COMMA = Regex(",")
    private const val ANY_SCHOOL = "0049010"
    private const val ANY_JOB = "0013010"
    private const val FOUNDER = "0013006"
    private const val MAX_AGE = 100
    private const val LOCAL_GOVERNMENT = "0054002"
    private val DISTRICT = Regex(".+[시군구]")
    private val SCHOLARSHIP_TITLE = Regex("장학|학자금")
    private const val INFRASTRUCTURE = "정책인프라구축"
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

    // "Education costs" covers online courses as much as tuition, so only a scholarship or tuition title is one.
    override fun interestFields(input: ProfileInput): Set<InterestField> {
        val classes = middleClasses(input)
        val fields = FIELDS.filter { (word, _) -> classes.any { word in it } }.map { it.second }.toSet()
        return if (SCHOLARSHIP_TITLE.containsMatchIn(input.title)) fields + InterestField.SCHOLARSHIP else fields
    }

    // Policy infrastructure (statistics, promotion, delivery systems) is run by government, not applied for.
    override fun applicable(input: ProfileInput) = middleClasses(input).none { INFRASTRUCTURE in it }

    override fun places(input: ProfileInput): List<Place> {
        localAgency(input)?.let { return listOf(Place(it.region.json(), PlaceBasis.AGENCY)) }
        return SourceProfiles.places(SourceProfiles.hintList(input, "regions"), PlaceBasis.COVERAGE)
    }

    override fun conditions(input: ProfileInput) = ExtractedConditions(age = age(input), region = region(input))

    // School level and employment status the member profile cannot confirm; "no limit" is its own code. A policy
    // for (prospective) founders only is left alone, since founders are what the startup stage already describes.
    override fun audience(input: ProfileInput): Set<Audience> {
        val schools = SourceProfiles.tokens(SourceProfiles.hint(input, "schoolCd"), COMMA)
        val jobs = SourceProfiles.tokens(SourceProfiles.hint(input, "jobCd"), COMMA)
        return setOfNotNull(
            Audience.SCHOOL.takeIf { schools.isNotEmpty() && ANY_SCHOOL !in schools },
            Audience.EMPLOYMENT.takeIf { jobs.isNotEmpty() && ANY_JOB !in jobs && jobs.any { it != FOUNDER } },
        )
    }

    private fun age(input: ProfileInput): AgeCondition? {
        val min = SourceProfiles.hint(input, "sprtTrgtMinAge")?.toIntOrNull()?.takeIf { it in 1 until MAX_AGE }
        val max = SourceProfiles.hint(input, "sprtTrgtMaxAge")?.toIntOrNull()?.takeIf { it in 1 until MAX_AGE }
        if (min == null && max == null) return null
        if (min != null && max != null && min > max) return null
        return AgeCondition(
            ConditionStatus.SPECIFIED,
            minAge = min,
            maxAge = max,
            evidence = "온통청년 지원 대상 나이: ${min ?: ""}~${max ?: ""}세",
            provenance = Provenance.SOURCE,
        )
    }

    private fun region(input: ProfileInput): RegionCondition? {
        localAgency(input)?.let { agency ->
            return RegionCondition(
                ConditionStatus.SPECIFIED,
                listOf(agency.region),
                subRegionOnly = agency.district,
                evidence = "온통청년 지자체 정책(지역 코드 전국): ${input.organization}",
                provenance = Provenance.SOURCE,
            )
        }
        val names = SourceProfiles.hintList(input, "regions")
        val regions = names.mapNotNull { Region.parse(it) }.distinct()
        if (Region.NATIONWIDE in names || regions.isEmpty()) return null
        val partial = SourceProfiles.hintList(input, "partialRegions").isNotEmpty()
        val scope = if (partial) " (일부 시·군·구)" else ""
        return RegionCondition(
            ConditionStatus.SPECIFIED,
            regions,
            subRegionOnly = partial,
            evidence = "온통청년 지역 코드: ${names.joinToString(", ")}$scope",
            provenance = Provenance.SOURCE,
        )
    }

    private data class LocalAgency(
        val region: Region,
        val district: Boolean,
    )

    // A few local governments list every district code in the country; their policies are still theirs, so the
    // registering agency's province stands in (a district office when the name goes on with a district).
    private fun localAgency(input: ProfileInput): LocalAgency? {
        if (SourceProfiles.hint(input, "pvsnInstGroupCd") != LOCAL_GOVERNMENT) return null
        if (Region.NATIONWIDE !in SourceProfiles.hintList(input, "regions")) return null
        val region = Region.leading(input.organization) ?: return null
        val next =
            input.organization
                .orEmpty()
                .substringAfter(" ", "")
                .substringBefore(" ")
        return LocalAgency(region, DISTRICT.matches(next))
    }

    private fun middleClasses(input: ProfileInput): List<String> =
        SourceProfiles.tokens(SourceProfiles.hint(input, "mclsfNm"), COMMA)
}
