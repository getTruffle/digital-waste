package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate

object KStartupNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1

    // Contact lines are unused and may name a person (private mail accounts appear), so they are not stored.
    private val CONTACT_FIELDS = listOf("prch_cnpl_no", "aply_mthd_eml_rcpt_istc")

    // Throws IllegalArgumentException when the item cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        node: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, KStartupItem::class.java)
        val externalId = item.pbancSn?.trim().orEmpty()
        require(externalId.isNotEmpty()) { "pbanc_sn is missing" }
        val rolling = KoreanDates.isRolling(item.pbancRcptEndDt)
        return AnnouncementDraft(
            source = Source.K_STARTUP,
            externalId = externalId,
            title = PlainText.of(item.bizPbancNm),
            organization = PlainText.orNull(item.pbancNtrpNm),
            category = PlainText.orNull(item.suptBizClsfc),
            applyStartDate = date(item.pbancRcptBgngDt, "pbanc_rcpt_bgng_dt"),
            applyEndDate = if (rolling) null else date(item.pbancRcptEndDt, "pbanc_rcpt_end_dt"),
            rolling = rolling,
            originalUrl = originalUrl(item.detlPgUrl, externalId),
            bodyText = body(item),
            sourceHints = hints(item),
            rawPayload = withoutContacts(node).toString(),
        )
    }

    private fun date(
        raw: String?,
        field: String,
    ): LocalDate? {
        if (raw.isNullOrBlank()) return null
        return requireNotNull(KoreanDates.parse(raw)) { "$field is not a date" }
    }

    private fun originalUrl(
        detailUrl: String?,
        externalId: String,
    ): String {
        val candidate = detailUrl?.trim().orEmpty()
        return if (Source.K_STARTUP.isOfficialUrl(candidate)) candidate else Source.K_STARTUP.originalUrl(externalId)
    }

    private fun withoutContacts(node: JsonNode): JsonNode {
        val item = requireNotNull(node as? ObjectNode) { "item is not an object" }
        return item.deepCopy().apply { CONTACT_FIELDS.forEach { remove(it) } }
    }

    private fun body(item: KStartupItem): String =
        listOf(
            "공고 내용" to item.pbancCtnt,
            "신청 대상" to item.aplyTrgtCtnt,
            "신청 제외 대상" to item.aplyExclTrgtCtnt,
            "지원 내용" to item.supportCtnt,
            "우대 사항" to item.prfnMatr,
            "선정 절차" to item.evalMethod,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n$it" } }
            .joinToString("\n\n")

    // Structured conditions are kept verbatim; analysis treats them as stronger signals than the LLM.
    private fun hints(item: KStartupItem): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "biz_trgt_age" to item.bizTrgtAge,
            "supt_regin" to item.suptRegin,
            "biz_enyy" to item.bizEnyy,
            "aply_trgt" to item.aplyTrgt,
            "supt_biz_clsfc" to item.suptBizClsfc,
        )
}
