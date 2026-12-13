package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.LocalDate

enum class ScholarshipDataset(
    val namespace: String,
    val idPrefix: String,
    val hint: String,
) {
    UNIVERSITY("15028252/v1", Source.SCHOLARSHIP_UNIVERSITY_PREFIX, "university"),
    HIGH_SCHOOL("15116988/v1", Source.SCHOLARSHIP_HIGH_SCHOOL_PREFIX, "high_school"),

    // Study-abroad scholarships carry no recruitment dates, so they stay undated.
    OVERSEAS("15145372/v1", Source.SCHOLARSHIP_OVERSEAS_PREFIX, "overseas"),
}

object ScholarshipNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1

    // The row number changes with every monthly file, so institution + scholarship name is the stable identity.
    fun normalize(
        node: JsonNode,
        dataset: ScholarshipDataset,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, ScholarshipItem::class.java)
        val institution = PlainText.of(item.institution)
        val name = PlainText.of(item.name)
        require(institution.isNotEmpty() && name.isNotEmpty()) { "institution or scholarship name is missing" }
        val externalId = "${dataset.idPrefix}$institution|$name"
        return AnnouncementDraft(
            source = Source.KOSAF_SCHOLARSHIP,
            externalId = externalId,
            title = name,
            organization = institution,
            category = PlainText.orNull(item.kind),
            applyStartDate = date(item.startDate),
            applyEndDate = date(item.endDate),
            rolling = false,
            originalUrl = Source.KOSAF_SCHOLARSHIP.originalUrl(externalId),
            bodyText = body(item),
            sourceHints = hints(item, dataset),
            rawPayload = node.toString(),
        )
    }

    private fun date(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return requireNotNull(KoreanDates.parse(raw)) { "recruitment date is not a date" }
    }

    private fun body(item: ScholarshipItem): String =
        listOf(
            "지원 내역" to item.benefit,
            "성적 기준" to item.grades,
            "언어 기준" to item.language,
            "소득 기준" to item.income,
            "특정 자격" to item.qualification,
            "지역 거주" to item.residence,
            "자격 제한" to item.restriction,
            "추천 필요" to item.recommendation,
            "선발 방법" to item.selection,
            "선발 인원" to item.quota,
            "제출 서류" to item.documents,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n$it" } }
            .joinToString("\n\n")

    // Structured eligibility columns are kept verbatim; the homepage is kept but never used as the tracked link.
    private fun hints(
        item: ScholarshipItem,
        dataset: ScholarshipDataset,
    ): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "dataset" to dataset.hint,
            "운영기관구분" to item.institutionType,
            "상품구분" to item.kind,
            "학자금유형구분" to item.supportType,
            "대학구분" to item.universityType,
            "학교구분" to item.schoolType,
            "학년구분" to item.grade,
            "학과구분" to item.major,
            "홈페이지 주소" to (item.homepage ?: item.homepageNoSpace),
        )
}
