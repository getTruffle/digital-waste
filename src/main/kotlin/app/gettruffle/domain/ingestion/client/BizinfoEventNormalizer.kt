package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import app.gettruffle.global.common.text.Contacts
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate

object BizinfoEventNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1
    private const val RANGE = "~"
    private const val SITE = "https://www.bizinfo.go.kr"

    // Attachment paths embed download tokens and are never stored.
    private val DROPPED_FIELDS = listOf("flpthNm", "fileNm", "printFlpthNm", "printFileNm")

    // Throws IllegalArgumentException when the item cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        node: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, BizinfoEventItem::class.java)
        val externalId = item.eventInfoId?.trim().orEmpty()
        require(externalId.isNotEmpty()) { "eventInfoId is missing" }
        val period = period(item.rceptPd, item.eventBeginEndDe)
        return AnnouncementDraft(
            source = Source.BIZINFO_EVENT,
            externalId = externalId,
            title = PlainText.of(item.nttNm),
            organization = PlainText.orNull(item.originEngnNm),
            category = PlainText.orNull(item.pldirSportRealmLclasCodeNm),
            applyStartDate = period.start,
            applyEndDate = period.end,
            rolling = period.rolling,
            originalUrl = originalUrl(item.bizinfoUrl, externalId),
            bodyText = body(item),
            sourceHints = hints(item, period.basis),
            rawPayload = withoutDroppedFields(node).toString(),
        )
    }

    private data class Period(
        val start: LocalDate?,
        val end: LocalDate?,
        val rolling: Boolean,
        val basis: String? = null,
    )

    // Registration dates win. Without a registration deadline the event's last day closes it, because a finished event
    // cannot be applied to; open-ended wording stays rolling only when the event itself has no dates.
    private fun period(
        registration: String?,
        event: String?,
    ): Period {
        val (start, end) = range(registration)
        if (end != null) return Period(start, end, rolling = false, basis = BASIS_REGISTRATION)
        val eventEnd = range(event).second
        if (eventEnd != null) {
            return Period(start?.takeIf { it <= eventEnd }, eventEnd, rolling = false, basis = BASIS_EVENT_END)
        }
        return Period(start, null, rolling = KoreanDates.isRolling(registration) || KoreanDates.isRolling(event))
    }

    // "2026-12-01 ~ 2026-12-14", "~ 2026-12-14", "2026-04-20 ~" and "20261221 ~ 20261221" all occur; a reversed range
    // is treated as having no dates.
    private fun range(raw: String?): Pair<LocalDate?, LocalDate?> {
        val text = raw?.trim().orEmpty()
        if (RANGE !in text) return null to null
        val parts = text.split(RANGE, limit = 2).map { it.trim() }
        val start = KoreanDates.parse(parts[0])
        val end = KoreanDates.parse(parts[1])
        if (start != null && end != null && start > end) return null to null
        return start to end
    }

    private fun originalUrl(
        detailPath: String?,
        externalId: String,
    ): String {
        val path = detailPath?.trim().orEmpty()
        // Only a site-relative path is joined; "//host/..." would be read as another host by browsers.
        val candidate = if (path.startsWith("/") && !path.startsWith("//")) SITE + path else path
        return if (Source.BIZINFO_EVENT.isOfficialUrl(
                candidate,
            )
        ) {
            candidate
        } else {
            Source.BIZINFO_EVENT.originalUrl(externalId)
        }
    }

    private fun body(item: BizinfoEventItem): String =
        listOf(
            "행사 내용" to item.nttCn,
            "행사 유형" to item.eventInfoTyNm,
            "지역" to item.areaNm,
            "행사 기간" to item.eventBeginEndDe,
            "접수 기간" to item.rceptPd,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")

    // Structured signals kept verbatim; the organizer's own link is unverified and stays in the payload only. The deadline
    // basis tells screens and reminders when the end date is the event's last day rather than a stated deadline.
    private fun hints(
        item: BizinfoEventItem,
        deadlineBasis: String?,
    ): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "deadlineBasis" to deadlineBasis,
            "rceptPd" to item.rceptPd,
            "eventBeginEndDe" to item.eventBeginEndDe,
            "eventInfoTyNm" to item.eventInfoTyNm,
            "areaNm" to item.areaNm,
            "pldirSportRealmLclasCodeNm" to item.pldirSportRealmLclasCodeNm,
            "hashtags" to item.hashtags,
        )

    private fun withoutDroppedFields(node: JsonNode): JsonNode {
        val item = requireNotNull(node as? ObjectNode) { "item is not an object" }
        return item.deepCopy().apply {
            DROPPED_FIELDS.forEach { remove(it) }
            // Entities and links can hide contacts that text redaction misses; the plain text is the body already.
            remove(CONTENT)
        }
    }

    private const val CONTENT = "nttCn"
    private const val BASIS_REGISTRATION = "registration"
    private const val BASIS_EVENT_END = "eventEnd"
}
