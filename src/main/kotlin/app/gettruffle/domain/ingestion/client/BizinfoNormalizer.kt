package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate

object BizinfoNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1
    private const val VARIES_BY_PROGRAM = "상이"
    private const val RANGE = "~"

    // Contact and application lines are unused and often carry personal mail addresses; attachment paths embed
    // download tokens. None of them are stored.
    private val DROPPED_FIELDS =
        listOf("refrncNm", "reqstMthPapersCn", "flpthNm", "fileNm", "printFlpthNm", "printFileNm")

    // Throws IllegalArgumentException when the item cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        node: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, BizinfoItem::class.java)
        val externalId = item.pblancId?.trim().orEmpty()
        require(externalId.isNotEmpty()) { "pblancId is missing" }
        val period = period(item.reqstBeginEndDe)
        return AnnouncementDraft(
            source = Source.BIZINFO,
            externalId = externalId,
            title = PlainText.of(item.pblancNm),
            organization = PlainText.orNull(item.excInsttNm) ?: PlainText.orNull(item.jrsdInsttNm),
            category = PlainText.orNull(item.pldirSportRealmLclasCodeNm),
            applyStartDate = period.start,
            applyEndDate = period.end,
            rolling = period.rolling,
            originalUrl = originalUrl(item.pblancUrl, externalId),
            bodyText = body(item),
            sourceHints = hints(item),
            rawPayload = withoutDroppedFields(node).toString(),
        )
    }

    private data class Period(
        val start: LocalDate?,
        val end: LocalDate?,
        val rolling: Boolean,
    )

    // A "start ~ end" range or an open-until-filled phrase. The feed only lists open announcements, so any other
    // wording (per-program dates, typos) is kept undated rather than dropped; the raw text stays in the hints.
    private fun period(raw: String?): Period {
        val text = raw?.trim().orEmpty()
        if (KoreanDates.isRolling(text)) return Period(null, null, rolling = true)
        if (text.isEmpty() || VARIES_BY_PROGRAM in text || RANGE !in text) return Period(null, null, rolling = false)
        val parts = text.split(RANGE).map { it.trim() }
        require(parts.size == 2) { "reqstBeginEndDe is not a period" }
        return Period(date(parts[0]), date(parts[1]), rolling = false)
    }

    private fun date(raw: String): LocalDate? {
        if (raw.isEmpty()) return null
        return requireNotNull(KoreanDates.parse(raw)) { "reqstBeginEndDe holds a non-date" }
    }

    private fun originalUrl(
        detailUrl: String?,
        externalId: String,
    ): String {
        val candidate = detailUrl?.trim().orEmpty()
        return if (Source.BIZINFO.isOfficialUrl(candidate)) candidate else Source.BIZINFO.originalUrl(externalId)
    }

    private fun body(item: BizinfoItem): String =
        listOf(
            "소관 기관" to item.jrsdInsttNm,
            "수행 기관" to item.excInsttNm,
            "사업 개요" to item.bsnsSumryCn,
            "지원 대상" to item.trgetNm,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n$it" } }
            .joinToString("\n\n")

    // Structured signals kept verbatim; the hashtags list the regions an announcement covers.
    private fun hints(item: BizinfoItem): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "reqstBeginEndDe" to item.reqstBeginEndDe,
            "pldirSportRealmLclasCodeNm" to item.pldirSportRealmLclasCodeNm,
            "trgetNm" to item.trgetNm,
            "hashtags" to item.hashtags,
        )

    private fun withoutDroppedFields(node: JsonNode): JsonNode {
        val item = requireNotNull(node as? ObjectNode) { "item is not an object" }
        return item.deepCopy().apply { DROPPED_FIELDS.forEach { remove(it) } }
    }
}
