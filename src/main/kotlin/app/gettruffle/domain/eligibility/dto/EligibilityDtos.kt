package app.gettruffle.domain.eligibility.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonValue

// Five-year bands with the common cut-offs (24, 29, 34, 39) as edges; the last band has no upper bound.
enum class AgeBand(
    val minAge: Int,
    val maxAge: Int?,
    val label: String,
) {
    AGE_14_19(14, 19, "14~19세"),
    AGE_20_24(20, 24, "20~24세"),
    AGE_25_29(25, 29, "25~29세"),
    AGE_30_34(30, 34, "30~34세"),
    AGE_35_39(35, 39, "35~39세"),
    AGE_40_PLUS(40, null, "40세 이상"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Provinces after the 2026 reorganisation: Gwangju and Jeonnam merged into one (owner decision D24, 2026-12-13,
// matching official feeds that already use the merged name). The old names still parse to the merged province.
enum class Region(
    private val names: List<String>,
) {
    SEOUL(listOf("서울특별시", "서울시", "서울")),
    BUSAN(listOf("부산광역시", "부산시", "부산")),
    DAEGU(listOf("대구광역시", "대구시", "대구")),
    INCHEON(listOf("인천광역시", "인천시", "인천")),
    DAEJEON(listOf("대전광역시", "대전시", "대전")),
    ULSAN(listOf("울산광역시", "울산시", "울산")),
    SEJONG(listOf("세종특별자치시", "세종시", "세종")),
    GYEONGGI(listOf("경기도", "경기")),
    GANGWON(listOf("강원특별자치도", "강원도", "강원")),
    CHUNGBUK(listOf("충청북도", "충북")),
    CHUNGNAM(listOf("충청남도", "충남")),
    JEONBUK(listOf("전북특별자치도", "전라북도", "전북")),

    // The short city form is left out: it is also a city in Gyeonggi.
    JEONNAM_GWANGJU(listOf("전남광주통합특별시", "전남광주", "광주광역시", "광주", "전라남도", "전남")),
    GYEONGBUK(listOf("경상북도", "경북")),
    GYEONGNAM(listOf("경상남도", "경남")),
    JEJU(listOf("제주특별자치도", "제주도", "제주")),
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    // The short name shown in reasons; the merged province keeps both former names.
    val label: String get() = if (this == JEONNAM_GWANGJU) "전남광주" else names.last()

    // Whether the text names this province. A short name is skipped inside a word it starts: the economy (경기 침체),
    // a turning point (대전환), a king (세종대왕), a by-product (부산물), and the city of 광주 in Gyeonggi (광주시).
    fun mentionedIn(text: String): Boolean =
        names.any { name ->
            NOT_A_PROVINCE[name]?.containsMatchIn(text) ?: (name in text)
        }

    companion object {
        // What may follow a short name when it is not the province.
        private val NOT_A_PROVINCE =
            mapOf(
                "광주" to "시",
                "경기" to "장|력|\\s*(?:침체|불황|부양|회복|둔화|변동|악화|활성|하강|위축|전망)",
                "대전" to "환|제",
                "세종" to "대왕|문화|학당",
                "부산" to "물",
            ).mapValues { (name, after) -> Regex("$name(?!$after)") }
        const val NATIONWIDE = "전국"

        // Longest names first so the merged province name wins over the old short one it starts with.
        private val BY_NAME =
            entries.flatMap { region -> region.names.map { it to region } }.sortedByDescending { it.first.length }

        // Exact province names only; a district or a typo is never guessed.
        fun parse(raw: String?): Region? {
            val text = raw?.trim().orEmpty()
            return BY_NAME.firstOrNull { (name, _) -> text == name }?.second
        }

        // The province an agency name starts with, followed by a space and the district.
        fun leading(raw: String?): Region? {
            val text = raw?.trim().orEmpty()
            return BY_NAME.firstOrNull { (name, _) -> text == name || text.startsWith("$name ") }?.second
        }
    }
}

enum class StartupStage(
    val label: String,
) {
    PRE_FOUNDING("예비창업자"),
    UNDER_1_YEAR("창업 1년 미만"),
    YEARS_1_TO_3("창업 1년 이상 3년 미만"),
    YEARS_3_TO_7("창업 3년 이상 7년 미만"),
    OVER_7_YEARS("창업 7년 이상"),

    // A member with no plan to found a business (student, job seeker, employee). Never an allowed stage in a condition.
    NONE("창업 계획 없음"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        val FOUNDED = setOf(UNDER_1_YEAR, YEARS_1_TO_3, YEARS_3_TO_7, OVER_7_YEARS)
    }
}

// What a member is doing now; several may apply (a student who also runs a business).
enum class MemberStatus(
    val label: String,
) {
    STUDENT("학생"),
    JOB_SEEKING("구직 중"),
    EMPLOYED("재직 중"),
    BUSINESS_OWNER("사업 운영 중"),
    MILITARY("군 복무 중"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class SchoolLevel(
    val label: String,
) {
    HIGH_SCHOOL("고등학생"),
    UNIVERSITY("대학생"),
    GRADUATE("대학원생"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// The industry of a member's business, used only to order the feed.
enum class Industry(
    val label: String,
) {
    MANUFACTURING("제조"),
    IT_SOFTWARE("IT·소프트웨어"),
    FOOD("식품·외식"),
    TOURISM("관광·서비스"),
    AGRICULTURE("농림·수산"),
    CONTENT("문화·콘텐츠"),
    COMMERCE("유통·커머스"),
    BIO_HEALTH("바이오·헬스"),
    ENERGY_ENVIRONMENT("에너지·환경"),
    FASHION_BEAUTY("패션·뷰티"),
    OTHER("기타"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// SCHOLARSHIP and MARKET were added for scholarships and sales-channel programs (owner decision 2026-12-13).
enum class InterestField {
    COMMERCIALIZATION,
    R_AND_D,
    FACILITY_INCUBATION,
    MENTORING_EDUCATION,
    EVENT_NETWORK,
    LOAN,
    HIRING,
    GLOBAL,
    MARKET,
    YOUTH_JOBS,
    HOUSING,
    WELFARE_CULTURE,
    SCHOLARSHIP,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class ConditionStatus {
    SPECIFIED,
    NOT_MENTIONED,
    AMBIGUOUS,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class RegionBasis {
    RESIDENCE,
    BUSINESS_LOCATION,
    UNSPECIFIED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Where a condition came from: the source's own structured field, or extraction from the text.
enum class Provenance {
    SOURCE,
    LLM,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

data class AgeCondition(
    val status: ConditionStatus,
    val minAge: Int? = null,
    val maxAge: Int? = null,
    val evidence: String? = null,
    val provenance: Provenance,
)

data class RegionCondition(
    val status: ConditionStatus,
    val regions: List<Region> = emptyList(),
    val subRegionOnly: Boolean = false,
    val basis: RegionBasis = RegionBasis.UNSPECIFIED,
    val evidence: String? = null,
    val provenance: Provenance,
)

data class StageCondition(
    val status: ConditionStatus,
    val allowed: List<StartupStage> = emptyList(),
    val evidence: String? = null,
    val provenance: Provenance,
)

data class OtherCondition(
    val label: String,
    val description: String,
    val evidence: String?,
    // Null in analyses made before categories (v7 and earlier); OtherCategory.of then reads the label.
    val category: OtherCategory? = null,
) {
    // A function, not a property, so it is never written into the stored conditions.
    fun resolvedCategory(): OtherCategory = category ?: OtherCategory.of(label, description)
}

// What kind of requirement an extra condition is. Every kind but OTHER (paperwork, no double funding) is a core
// requirement about the person that a profile of age, province and stage cannot confirm.
enum class OtherCategory(
    val label: String,
) {
    EMPLOYMENT("취업 상태"),
    STUDENT("학생 신분"),
    MILITARY("군 복무"),
    BUSINESS("사업자 요건"),
    INCOME("소득·재산"),
    HOUSEHOLD("가구·주거"),
    SPECIAL_GROUP("특정 대상"),
    FARMING("농어업"),
    OTHER("기타"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        // For analyses without a category: the first kind whose words appear in the label or description.
        private val WORDS =
            listOf(
                SPECIAL_GROUP to Regex("장애|한부모|자립준비|보호종료|국가유공|보훈|다문화|북한이탈|외국인|학교\\s*밖|경계선"),
                MILITARY to Regex("군\\s*복무|병사|장병|군인|제대|전역|복무\\s*중"),
                EMPLOYMENT to Regex("미취업|구직|실업|취업\\s*준비|재직|근로자|직장|고용보험|취업\\s*상태"),
                STUDENT to Regex("재학|휴학|학생|학교|학년|전공|졸업\\s*예정"),
                FARMING to Regex("농업|어업|임업|농지|농어|경영체|귀농|귀어"),
                INCOME to Regex("소득|재산|수급|차상위|저소득|신용|부채|자산"),
                HOUSEHOLD to Regex("무주택|주택\\s*소유|세대주|가구|혼인|신혼|자녀|출산|임신|부부"),
                BUSINESS to Regex("사업자|업종|매출|소상공인|법인|중소기업|창업\\s*기업|상시\\s*근로자"),
            )

        private val EXPLANATION = Regex("예외|대체\\s*경로|다른\\s*길")

        fun of(
            label: String,
            description: String,
        ): OtherCategory {
            if (EXPLANATION.containsMatchIn(label)) return OTHER
            val text = "$label $description"
            return WORDS.firstOrNull { (_, words) -> words.containsMatchIn(text) }?.first ?: OTHER
        }
    }
}

// The analysis output shape. A null condition means nothing has been said about it yet, which differs from
// NOT_MENTIONED (the text sets no such limit). Source fields only ever give SPECIFIED, never NOT_MENTIONED.
// schemaVersion is written with every stored copy and skipped on reading, where it is always the constant.
@JsonIgnoreProperties(value = ["schemaVersion"], allowGetters = true)
data class ExtractedConditions(
    val age: AgeCondition? = null,
    val region: RegionCondition? = null,
    val stage: StageCondition? = null,
    val others: List<OtherCondition> = emptyList(),
) {
    val schemaVersion: Int = SCHEMA_VERSION

    companion object {
        const val SCHEMA_VERSION = 1
    }
}

enum class ConditionResult {
    MATCH,
    MISMATCH,
    UNKNOWN,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class Verdict {
    ELIGIBLE,
    NEEDS_CHECK,
    INELIGIBLE,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class ConditionKey {
    AGE,
    REGION,
    STAGE,
    APPLICANT,
    STUDENT,
    TARGET_GROUP,
    REQUIREMENT,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// What the member told us; the region is where they live. Missing values leave a condition UNKNOWN, never MISMATCH.
data class ApplicantProfile(
    val ageBand: AgeBand? = null,
    val region: Region? = null,
    val stage: StartupStage? = null,
    val statuses: Set<MemberStatus> = emptySet(),
    val schoolLevel: SchoolLevel? = null,
    val industry: Industry? = null,
)

// textIncomplete: the body was cut or is only an overview (details in attachments), so neither "not mentioned" nor
// a conflict is conclusive. textOutdated: the text conditions come from an earlier version of the announcement.
// organizationOnly: businesses or bodies file the application. studentOnly: a scholarship, whose school conditions
// the profile cannot check yet. Each of these keeps a member at NEEDS_CHECK at best, never adds a MISMATCH.
data class EvaluationFlags(
    val textIncomplete: Boolean = false,
    val textOutdated: Boolean = false,
    val organizationOnly: Boolean = false,
    val studentOnly: Boolean = false,
    // The group the announcement is for (soldiers, newlyweds), which a profile cannot confirm.
    val targetGroup: String? = null,
    // Kinds of core extra requirement the text states (military service, income), which a profile cannot confirm.
    val requirements: List<OtherCategory> = emptyList(),
    // An extra condition was dropped because its quote is not in the body; it may have been a core requirement.
    val unverifiedRequirements: Boolean = false,
    // The analysis judged it something nobody applies for (internal project, information service, advert). Unverified,
    // so it never hides the announcement; it only asks the member to check.
    val maybeNotApplicable: Boolean = false,
)

// provenance: LLM means the evidence is a verified word-for-word quote of the announcement body; SOURCE means it is
// a description of the source's structured field written by Truffle. Null when no condition stands behind the reason.
data class ConditionReason(
    val condition: ConditionKey,
    val result: ConditionResult,
    val message: String,
    val evidence: String?,
    val provenance: Provenance? = null,
)

data class EligibilityResult(
    val verdict: Verdict,
    val reasons: List<ConditionReason>,
    val additionalChecks: List<OtherCondition>,
    val engineVersion: Int,
) {
    val additionalCheckCount: Int get() = additionalChecks.size
}
