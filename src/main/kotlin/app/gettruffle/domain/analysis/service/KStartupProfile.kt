package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.eligibility.dto.AgeCondition
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Provenance
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.RegionBasis
import app.gettruffle.domain.eligibility.dto.RegionCondition
import app.gettruffle.domain.eligibility.dto.StageCondition
import app.gettruffle.domain.eligibility.dto.StartupStage

object KStartupProfile : SourceProfile {
    private val COMMA = Regex(",")
    private const val EVENT_CATEGORY = "행사ㆍ네트워크"
    private const val LOAN_CATEGORY = "융자ㆍ보증"
    private val INDIVIDUALS = setOf("청소년", "대학생", "일반인")
    private val ORGANIZATIONS = setOf("대학", "연구기관", "일반기업", "1인 창조기업")
    private val FIELDS =
        mapOf(
            "사업화" to setOf(InterestField.COMMERCIALIZATION),
            "기술개발(R&D)" to setOf(InterestField.R_AND_D),
            "시설ㆍ공간ㆍ보육" to setOf(InterestField.FACILITY_INCUBATION),
            "멘토링ㆍ컨설팅ㆍ교육" to setOf(InterestField.MENTORING_EDUCATION),
            "창업교육" to setOf(InterestField.MENTORING_EDUCATION),
            EVENT_CATEGORY to setOf(InterestField.EVENT_NETWORK),
            LOAN_CATEGORY to setOf(InterestField.LOAN),
            "인력" to setOf(InterestField.HIRING),
            "글로벌" to setOf(InterestField.GLOBAL),
            "판로ㆍ해외진출" to setOf(InterestField.MARKET, InterestField.GLOBAL),
        )

    // Ticking every age bucket means no age limit. Narrower ticks are coarser than the real limit (a 19-and-over
    // program may tick only the 20~39 bucket), so they are left to the text analysis.
    private val ALL_AGE_BUCKETS = setOf("만 20세 미만", "만 20세 이상 ~ 만 39세 이하", "만 40세 이상")

    // Business-age buckets inside each stage; a stage counts only when all of its buckets are ticked. The 10-year
    // bucket covers only part of the open-ended last stage, so its presence leaves the stage condition unknown.
    private val STAGE_BUCKETS =
        linkedMapOf(
            StartupStage.PRE_FOUNDING to setOf("예비창업자"),
            StartupStage.UNDER_1_YEAR to setOf("1년미만"),
            StartupStage.YEARS_1_TO_3 to setOf("2년미만", "3년미만"),
            StartupStage.YEARS_3_TO_7 to setOf("5년미만", "7년미만"),
        )
    private const val PARTIAL_LAST_BUCKET = "10년미만"

    override fun kind(input: ProfileInput) =
        if (category(input) == EVENT_CATEGORY) AnnouncementKind.EVENT else AnnouncementKind.SUPPORT_PROGRAM

    override fun applicantType(input: ProfileInput): ApplicantType {
        val targets = SourceProfiles.tokens(SourceProfiles.hint(input, "aply_trgt"), COMMA)
        return SourceProfiles.applicant(targets.any { it in INDIVIDUALS }, targets.any { it in ORGANIZATIONS })
    }

    override fun interestFields(input: ProfileInput) = FIELDS[category(input)].orEmpty()

    override fun places(input: ProfileInput): List<Place> =
        SourceProfiles.places(regionTokens(input), PlaceBasis.COVERAGE)

    override fun loan(input: ProfileInput) = category(input) == LOAN_CATEGORY

    override fun conditions(input: ProfileInput) =
        ExtractedConditions(age = age(input), region = region(input), stage = stage(input))

    private fun age(input: ProfileInput): AgeCondition? {
        val raw = SourceProfiles.hint(input, "biz_trgt_age") ?: return null
        if (SourceProfiles.tokens(raw, COMMA).toSet() != ALL_AGE_BUCKETS) return null
        return AgeCondition(
            ConditionStatus.NOT_MENTIONED,
            evidence = "biz_trgt_age: $raw",
            provenance = Provenance.SOURCE,
        )
    }

    private fun region(input: ProfileInput): RegionCondition? {
        val names = regionTokens(input)
        if (names.isEmpty()) return null
        val evidence = "supt_regin: ${names.joinToString(",")}"
        if (Region.NATIONWIDE in names) {
            return RegionCondition(ConditionStatus.NOT_MENTIONED, evidence = evidence, provenance = Provenance.SOURCE)
        }
        val regions = names.map { Region.parse(it) ?: return null }.distinct().sortedBy { it.ordinal }
        return RegionCondition(
            status = ConditionStatus.SPECIFIED,
            regions = regions,
            basis = RegionBasis.UNSPECIFIED,
            evidence = evidence,
            provenance = Provenance.SOURCE,
        )
    }

    private fun stage(input: ProfileInput): StageCondition? {
        val raw = SourceProfiles.hint(input, "biz_enyy") ?: return null
        val ticked = SourceProfiles.tokens(raw, COMMA).toSet()
        val known = STAGE_BUCKETS.values.flatten().toSet()
        if (ticked.isEmpty() || PARTIAL_LAST_BUCKET in ticked || !known.containsAll(ticked)) return null
        val partial =
            STAGE_BUCKETS.values.any { buckets ->
                buckets.any { it in ticked } && !ticked.containsAll(buckets)
            }
        if (partial) return null
        val allowed = STAGE_BUCKETS.filterValues { ticked.containsAll(it) }.keys.toList()
        return StageCondition(
            ConditionStatus.SPECIFIED,
            allowed,
            evidence = "biz_enyy: $raw",
            provenance = Provenance.SOURCE,
        )
    }

    private fun regionTokens(input: ProfileInput) =
        SourceProfiles.tokens(SourceProfiles.hint(input, "supt_regin"), COMMA)

    // The category arrives HTML-decoded, but older rows may still carry the entity.
    private fun category(input: ProfileInput) = input.category?.replace("&amp;", "&")?.trim()
}
