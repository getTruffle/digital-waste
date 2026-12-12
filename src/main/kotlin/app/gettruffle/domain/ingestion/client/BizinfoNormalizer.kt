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

    // Dates win over phrases, so "2026-12-01 ~ 2026-12-31 (first come)" keeps its deadline. The feed only lists open
    // announcements, so other wording (per-program dates, typos) is kept undated rather than dropped; hints keep the text.
    private fun period(raw: String?): Period {
        val text = raw?.trim().orEmpty()
        if (RANGE in text) return range(text)
        if (KoreanDates.isRolling(text)) return Period(null, null, rolling = true)
        return Period(null, null, rolling = false)
    }

    private fun range(text: String): Period {
        val parts = text.split(RANGE).map { it.trim() }
        require(parts.size == 2) { "reqstBeginEndDe is not a period" }
        val start = KoreanDates.parse(parts[0])
        require(parts[0].isEmpty() || start != null) { "reqstBeginEndDe start is not a date" }
        val end = KoreanDates.parse(parts[1])
        if (end != null || parts[1].isEmpty()) return Period(start, end, rolling = false)
        require(KoreanDates.isRolling(parts[1])) { "reqstBeginEndDe end is not a date" }
        return Period(start, null, rolling = true)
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
