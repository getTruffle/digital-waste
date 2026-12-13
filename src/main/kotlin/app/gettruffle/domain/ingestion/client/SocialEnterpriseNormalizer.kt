package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.Contacts
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode

object SocialEnterpriseNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1

    // Year, kind and number; the original link is built from it, so anything else is rejected.
    private val KEY = Regex("""\d{4}-[PUG]-\d+""")

    // The contact line often holds an officer's mobile number and the team name narrows it down. The HTML body can
    // hide contacts in links (mail-tracking URLs, entities), and its plain text is already in the body, so the raw
    // copy is dropped too.
    private val DROPPED_FIELDS = listOf("pbancTel", "jrsdInstNm", "content")

    // Throws IllegalArgumentException when the item cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        node: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val item = json.treeToValue(node, SocialEnterpriseItem::class.java)
        val externalId = item.pbancKey?.trim().orEmpty()
        require(KEY.matches(externalId)) { "pbancKey is not year-kind-number" }
        return AnnouncementDraft(
            source = Source.SOCIAL_ENTERPRISE,
            externalId = externalId,
            title = PlainText.of(item.pbancNm),
            organization = PlainText.orNull(item.excnInstNm) ?: PlainText.orNull(item.sprvsnInstNm),
            category = category(item.bizClsfCdNm),
            applyStartDate = date(item.pbancBgngYmd),
            applyEndDate = date(item.pbancEndYmd),
            rolling = false,
            originalUrl = Source.SOCIAL_ENTERPRISE.originalUrl(externalId),
            bodyText = body(item),
            sourceHints = hints(item),
            rawPayload = payload(node),
        )
    }

    private fun date(raw: String?) =
        raw?.takeIf { it.isNotBlank() }?.let {
            requireNotNull(
                KoreanDates.parse(it),
            ) { "announcement date is not a date" }
        }

    // A few rows list several comma-separated classes past the column limit; then only the first is kept and the
    // hints keep them all.
    private fun category(raw: String?): String? {
        val text = PlainText.orNull(raw) ?: return null
        return if (text.length <= AnnouncementDraft.MAX_CATEGORY) text else text.substringBefore(",").trim()
    }

    private fun body(item: SocialEnterpriseItem): String =
        listOf(
            "주관 기관" to item.sprvsnInstNm,
            "수행 기관" to item.excnInstNm,
            "지원 대상" to item.pbancTrgtCdNm,
            "지원 지역" to item.sprtRgnNm,
            "공고 내용" to item.content,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")

    // Structured signals kept verbatim. The status label is left out because it flips on the closing day and would
    // churn the hash; the application link points at many unverified hosts and stays in the payload only.
    private fun hints(item: SocialEnterpriseItem): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "pbancTrgtCdNm" to item.pbancTrgtCdNm,
            "sprtRgnNm" to item.sprtRgnNm,
            "bizClsfCdNm" to item.bizClsfCdNm,
            "sprvsnInstNm" to item.sprvsnInstNm,
            "excnInstNm" to item.excnInstNm,
        )

    private fun payload(node: JsonNode): String {
        val item = requireNotNull(node as? ObjectNode) { "item is not an object" }
        return item.deepCopy().apply { DROPPED_FIELDS.forEach { remove(it) } }.toString()
    }
}
