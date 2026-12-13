package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.Contacts
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.LocalDate

data class SubsidyBatch(
    val drafts: List<AnnouncementDraft>,
    val rejectedIds: List<String>,
)

object SubsidyNormalizer {
    private const val HINTS_SCHEMA_VERSION = 1
    private val SERVICE_CATEGORY = Regex("""^\d+\.\s*(.+)$""")

    // Rows of one announcement repeat per sub-project; the last row seen wins. Out-of-scope rows are skipped, not failed.
    fun normalizeAll(
        rows: List<JsonNode>,
        json: JsonMapper,
    ): SubsidyBatch {
        val drafts = linkedMapOf<String, AnnouncementDraft>()
        val rejected = mutableListOf<String>()
        rows.filter { SubsidyScope.includes(it, json) }.forEach { row ->
            try {
                val draft = normalize(row, json)
                drafts[draft.externalId] = draft
            } catch (_: IllegalArgumentException) {
                rejected += SubsidyResponse.announcementId(row) ?: "?"
            }
        }
        return SubsidyBatch(drafts.values.toList(), rejected)
    }

    // Throws IllegalArgumentException when the row cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        row: JsonNode,
        json: JsonMapper,
    ): AnnouncementDraft {
        val externalId = requireNotNull(SubsidyResponse.announcementId(row)) { "announcement id is missing" }
        val title = text(row, "PBLANC_NM") ?: text(row, "DDTLBZ_NM")
        require(title != null) { "announcement title is missing" }
        val attributes = SubsidyScope.attributes(row, json)
        val period = period(row)
        return AnnouncementDraft(
            source = Source.SUBSIDY,
            externalId = externalId,
            title = title,
            organization = text(row, "DLVPL_NM") ?: text(row, "JRSD_NM"),
            category =
                attributes.firstNotNullOfOrNull {
                    SERVICE_CATEGORY
                        .matchEntire(
                            it,
                        )?.groupValues
                        ?.get(1)
                        ?.trim()
                },
            applyStartDate = period.first,
            applyEndDate = period.second,
            rolling = false,
            originalUrl = originalUrl(row, externalId),
            bodyText = body(row),
            sourceHints = hints(row, attributes),
            rawPayload = payload(row),
        )
    }

    // Registration dates first, then the notice period; a reversed range is a typo and stays undated.
    private fun period(row: JsonNode): Pair<LocalDate?, LocalDate?> {
        val registration = date(row, "RCEPT_BEGIN_DE") to date(row, "RCEPT_END_DE")
        val dates = if (registration.first != null || registration.second != null) registration else notice(row)
        val (start, end) = dates
        return if (start != null && end != null && start > end) null to null else dates
    }

    private fun notice(row: JsonNode) = date(row, "PBLANC_BEGIN_DE") to date(row, "PBLANC_END_DE")

    private fun date(
        row: JsonNode,
        field: String,
    ): LocalDate? = text(row, field)?.let(KoreanDates::parse)

    private fun originalUrl(
        row: JsonNode,
        externalId: String,
    ): String {
        val candidate = row.path("PBLANC_POPUP_URL").asString("").trim()
        return if (Source.SUBSIDY.isOfficialUrl(candidate)) candidate else Source.SUBSIDY.originalUrl(externalId)
    }

    private fun body(row: JsonNode): String =
        listOf(
            "사업 목적" to "DTLBZ_BSNS_PURPS_DC",
            "지원 대상" to "SPORT_TRGET_CN",
            "제외 대상" to "EXCL_TRGET_CN",
            "선정 기준" to "SLCTN_STDR_DC",
            "지원 내용" to "SPORT_CN_DC",
            "지원 조건" to "SPORT_CND_CN",
            "접수 안내" to "RCEPT_PD_DC",
            "제출 서류" to "PRESENTN_PAPERS_GUIDANCE_CN",
            "선정 결과 안내" to "SLCTN_RESULT_DSPTH_MTH_CN",
        ).mapNotNull { (label, field) -> text(row, field)?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")

    // Structured signals kept verbatim: the common attributes, the ministry and sub-project, and where it runs.
    private fun hints(
        row: JsonNode,
        attributes: List<String>,
    ): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "CMMN_ATRB_NM" to attributes,
            "JRSD_NM" to text(row, "JRSD_NM"),
            "DTLBZ_NM" to text(row, "DTLBZ_NM"),
            "DDTLBZ_NM" to text(row, "DDTLBZ_NM"),
            "DLVPL_NM" to text(row, "DLVPL_NM"),
            "CTPRVN_NM" to text(row, "CTPRVN_NM"),
            "SIGNGU_NM" to text(row, "SIGNGU_NM"),
            "BSNSYEAR" to text(row, "BSNSYEAR"),
        )

    // Free text can carry officers' contacts, so every string value is redacted before it is stored.
    private fun payload(row: JsonNode): String {
        val copy = requireNotNull(row.deepCopy() as? ObjectNode) { "row is not an object" }
        row.properties().filter { (_, value) -> value.isString }.forEach { (name, value) ->
            copy.put(name, Contacts.redact(value.asString()))
        }
        return copy.toString()
    }

    private fun text(
        row: JsonNode,
        field: String,
    ): String? = PlainText.orNull(row.path(field).asString(""))
}
