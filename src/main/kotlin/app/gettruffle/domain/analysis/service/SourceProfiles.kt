package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionCondition
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper

// How one source's original fields map onto the common format. Only what the source states outright is mapped;
// everything else stays unknown for the AI analysis to fill.
interface SourceProfile {
    val linkKind: LinkKind get() = LinkKind.ANNOUNCEMENT

    fun kind(input: ProfileInput): AnnouncementKind

    fun applicantType(input: ProfileInput): ApplicantType

    fun interestFields(input: ProfileInput): Set<InterestField>

    fun places(input: ProfileInput): List<Place>

    fun loan(input: ProfileInput): Boolean = false

    fun conditions(input: ProfileInput): ExtractedConditions = ExtractedConditions()

    fun audience(input: ProfileInput): Set<Audience> = emptySet()

    fun applicable(input: ProfileInput): Boolean = true
}

object SourceProfiles {
    // Bump when any mapping or the stored shape changes; every stored copy is then rebuilt from the original.
    const val VERSION = 15
    const val NATIONWIDE = Place.NATIONWIDE

    // Applying leads to new borrowing: a loan, a guarantee-backed loan or a loan with subsidised interest (local
    // interest support nearly always comes with a new loan). Student-loan interest aid, help with debt in arrears,
    // fee, insurance and appraisal subsidies and investment-linked R&D grants are not loans.
    private val LOAN_TITLE =
        Regex("대출|융자|대여학자금|이차보전|이자|(특례|협약|특별|특화|평가|기술|자금)보증(?!기금|재단|수수료|료)|보증(사업|지원)")
    private val NOT_A_LOAN =
        Regex("학자금.{0,5}이자|연체|신용회복|상환지원|원금상환|분할상환|기한이익|채무조정|투[ㆍ·]?융자|담보대출연계|보증료|수수료|보험")

    // A home loan is still new borrowing, but not the business financing the "loan" interest stands for.
    private val HOUSING_LOAN = Regex("주택|전세|월세|임차|보금자리|디딤돌|버팀목|신생아|신혼")
    private val MAP = object : TypeReference<Map<String, Any?>>() {}

    // A venue says where an event is held, not where it is open, so it never narrows the region filter.
    private val FILTER_BASES = setOf(PlaceBasis.COVERAGE, PlaceBasis.AGENCY)

    fun build(
        input: ProfileInput,
        json: JsonMapper,
    ): ProfileDraft {
        val profile = of(input.source)
        val loan =
            (profile.loan(input) || LOAN_TITLE.containsMatchIn(input.title)) && !NOT_A_LOAN.containsMatchIn(input.title)
        val financing = loan && !HOUSING_LOAN.containsMatchIn(input.title)
        val interestFields = profile.interestFields(input) + if (financing) setOf(InterestField.LOAN) else emptySet()
        val places = profile.places(input).distinct()
        return ProfileDraft(
            kind = profile.kind(input),
            applicantType = profile.applicantType(input),
            periodType = periodType(input),
            linkKind = profile.linkKind,
            loan = loan,
            interestFields = interestFields.sortedBy { it.ordinal }.map { it.json() },
            places = places,
            regions = places.filter { it.basis in FILTER_BASES }.map { it.region }.distinct(),
            conditions = json.convertValue(profile.conditions(input), MAP),
            sections = ProfileSections.of(input.bodyText),
            audience = profile.audience(input).sortedBy { it.ordinal }.map { it.json() },
            applicable = profile.applicable(input),
        )
    }

    fun of(source: Source): SourceProfile =
        when (source) {
            Source.K_STARTUP -> KStartupProfile
            Source.BIZINFO -> BizinfoProfile
            Source.BIZINFO_EVENT -> BizinfoEventProfile
            Source.KOSAF_SCHOLARSHIP -> ScholarshipProfile
            Source.GOV24 -> Gov24Profile
            Source.SOCIAL_ENTERPRISE -> SocialEnterpriseProfile
            Source.SUBSIDY -> SubsidyProfile
            Source.YOUTH_CENTER -> YouthCenterProfile
        }

    private fun periodType(input: ProfileInput): PeriodType =
        when {
            input.rolling -> PeriodType.ROLLING
            input.applyStartDate == null && input.applyEndDate == null -> PeriodType.UNDATED
            hint(input, "deadlineBasis") == "eventEnd" -> PeriodType.EVENT_BASED
            else -> PeriodType.DATED
        }

    fun hint(
        input: ProfileInput,
        key: String,
    ): String? = (input.sourceHints[key] as? String)?.trim()?.takeIf { it.isNotEmpty() }

    fun hintList(
        input: ProfileInput,
        key: String,
    ): List<String> =
        (input.sourceHints[key] as? List<*>).orEmpty().mapNotNull {
            (it as? String)?.trim()?.ifEmpty { null }
        }

    fun tokens(
        raw: String?,
        separator: Regex,
    ): List<String> =
        raw
            .orEmpty()
            .split(separator)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    // Province names to places; "nationwide" when the source says so or lists every province. Unknown names are
    // dropped rather than guessed.
    fun places(
        names: List<String>,
        basis: PlaceBasis,
    ): List<Place> {
        if (names.any { it == Region.NATIONWIDE }) return listOf(Place(NATIONWIDE, basis))
        val regions = names.mapNotNull { Region.parse(it) }.toSet()
        if (regions.size == Region.entries.size) return listOf(Place(NATIONWIDE, basis))
        return regions.sortedBy { it.ordinal }.map { Place(it.json(), basis) }
    }

    // Provinces a source gives as where a program applies, as a region condition the engine uses only when the text
    // sets none, so members elsewhere get "check needed", never "ineligible". Nationwide or every province: none.
    fun sourceRegion(
        names: List<String>,
        field: String,
    ): RegionCondition? {
        if (names.any { it == Region.NATIONWIDE }) return null
        val regions = names.mapNotNull { Region.parse(it) }.distinct().sortedBy { it.ordinal }
        if (regions.isEmpty() || regions.size == Region.entries.size) return null
        return RegionCondition(
            ConditionStatus.SPECIFIED,
            regions,
            evidence = "$field: ${regions.joinToString(", ") { it.label }}",
            provenance = Provenance.SOURCE,
        )
    }

    fun applicant(
        individual: Boolean,
        organization: Boolean,
    ): ApplicantType =
        when {
            individual && organization -> ApplicantType.BOTH
            individual -> ApplicantType.INDIVIDUAL
            organization -> ApplicantType.ORGANIZATION
            else -> ApplicantType.UNKNOWN
        }
}
