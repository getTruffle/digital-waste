package app.gettruffle.domain.eligibility.dto

import com.fasterxml.jackson.annotation.JsonValue

enum class AgeBand {
    AGE_14_19,
    AGE_20_24,
    AGE_25_29,
    AGE_30_34,
    AGE_35_39,
    AGE_40_PLUS,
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

    // Whether the text names this province. The bare city name is skipped when the word for "city" follows it:
    // Gyeonggi has a city by that name too.
    fun mentionedIn(text: String): Boolean =
        names.any { name ->
            if (name == AMBIGUOUS_CITY) Regex("$name(?!시)").containsMatchIn(text) else name in text
        }

    companion object {
        private const val AMBIGUOUS_CITY = "광주"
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

enum class StartupStage {
    PRE_FOUNDING,
    UNDER_1_YEAR,
    YEARS_1_TO_3,
    YEARS_3_TO_7,
    OVER_7_YEARS,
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
)

// The analysis output shape. A null condition means nothing has been said about it yet, which differs from
// NOT_MENTIONED (the text sets no such limit). Source fields only ever give SPECIFIED, never NOT_MENTIONED.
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
