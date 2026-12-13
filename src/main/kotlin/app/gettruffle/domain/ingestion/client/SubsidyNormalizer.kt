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
    private const val AGENCIES_INCOMPLETE = "deliveryAgenciesIncomplete"
    private val SERVICE_CATEGORY = Regex("""^\d+\.\s*(.+)$""")

    // These differ between the sub-project rows of one announcement (one row per delivering agency), so no single row
    // speaks for the announcement: they become sorted lists in the hints or are left out.
    private val ROW_FIELDS =
        listOf(
            "DDTLBZ_ID",
            "DDTLBZ_NM",
            "DDTLBZ_UPDT_DT",
            "DDTLBZ_BSNS_PURPS_DC",
            "DDTLBZ_BSNS_SCALE_DC",
            "DLVPL_NM",
            "CTPRVN_NM",
            "SIGNGU_NM",
            "LEGALDONG_EMD_NM",
            "SPORT_CN_DC",
            "SPORT_CND_CN",
            "SPORT_BGAMT",
            "GOVSUBY",
            "LOCGOV_ALOTM",
            "SALM",
            "TGYL_YEAR_BSNS_AMOUNT",
            "BSNS_BEGIN_DE",
            "BSNS_END_DE",
            "BSNS_GUIDANCE_URL",
            "BSNS_POPUP_URL",
        )

    // Rows are grouped by announcement id first; out-of-scope rows are skipped, not failed.
    fun normalizeAll(
        rows: List<JsonNode>,
        json: JsonMapper,
    ): SubsidyBatch {
        val drafts = mutableListOf<AnnouncementDraft>()
        val rejected = mutableListOf<String>()
        rows
            .filter { SubsidyScope.includes(it, json) }
            .groupBy { SubsidyResponse.announcementId(it).orEmpty() }
            .forEach { (id, group) ->
                if (id.isEmpty()) {
                    rejected += "?"
                    return@forEach
                }
                try {
                    drafts += normalize(group, json)
                } catch (_: IllegalArgumentException) {
                    rejected += id
                }
            }
        return SubsidyBatch(drafts, rejected)
    }

    // Throws IllegalArgumentException when the rows cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        rows: List<JsonNode>,
        json: JsonMapper,
    ): AnnouncementDraft {
        require(rows.isNotEmpty()) { "no rows" }
        // Sorted so the same rows in any order give the same announcement and content hash.
        val sorted = rows.sortedWith(compareBy({ it.path("DDTLBZ_ID").asString("") }, { it.toString() }))
        val first = sorted.first()
        val externalId = requireNotNull(SubsidyResponse.announcementId(first)) { "announcement id is missing" }
        require(sorted.all { SubsidyResponse.announcementId(it) == externalId }) { "rows of different announcements" }
        val title = text(first, "PBLANC_NM") ?: distinct(sorted, "DDTLBZ_NM").singleOrNull()
        require(title != null) { "announcement title is missing or ambiguous" }
        val attributes = SubsidyScope.attributes(first, json)
        val period = period(first)
        return AnnouncementDraft(
            source = Source.SUBSIDY,
            externalId = externalId,
            title = title,
            organization =
                distinct(sorted, "DLVPL_NM").singleOrNull()?.takeIf { agenciesComplete(sorted) }
                    ?: text(first, "JRSD_NM"),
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
            originalUrl = Source.SUBSIDY.originalUrl(externalId),
            bodyText = body(first, sorted),
            sourceHints = hints(first, sorted, attributes),
            rawPayload = payload(first, sorted.size),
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

    // Announcement-level text comes from any row; per-agency support text only when every row agrees.
    private fun body(
        first: JsonNode,
        rows: List<JsonNode>,
    ): String {
        val announcement =
            listOf(
                "사업 목적" to text(first, "DTLBZ_BSNS_PURPS_DC"),
                "지원 대상" to text(first, "SPORT_TRGET_CN"),
                "제외 대상" to text(first, "EXCL_TRGET_CN"),
                "선정 기준" to text(first, "SLCTN_STDR_DC"),
                "지원 내용" to distinct(rows, "SPORT_CN_DC").singleOrNull(),
                "지원 조건" to distinct(rows, "SPORT_CND_CN").singleOrNull(),
                "접수 안내" to text(first, "RCEPT_PD_DC"),
                "제출 서류" to text(first, "PRESENTN_PAPERS_GUIDANCE_CN"),
                "선정 결과 안내" to text(first, "SLCTN_RESULT_DSPTH_MTH_CN"),
            )
        return announcement
            .mapNotNull { (label, value) -> value?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")
    }

    // The common attributes are beneficiary classification tags and the regions are where delivering agencies sit;
    // neither is an eligibility condition, which the basis markers spell out for later stages.
    private fun hints(
        first: JsonNode,
        rows: List<JsonNode>,
        attributes: List<String>,
    ): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "CMMN_ATRB_NM" to attributes,
            "attributesBasis" to "classification",
            "JRSD_NM" to text(first, "JRSD_NM"),
            "DTLBZ_NM" to text(first, "DTLBZ_NM"),
            "DDTLBZ_NM" to distinct(rows, "DDTLBZ_NM"),
            "DLVPL_NM" to distinct(rows, "DLVPL_NM"),
            "CTPRVN_NM" to distinct(rows, "CTPRVN_NM"),
            "SIGNGU_NM" to distinct(rows, "SIGNGU_NM"),
            "regionBasis" to "deliveryAgency",
            "rowCount" to rows.size,
            "BSNSYEAR" to text(first, "BSNSYEAR"),
        ).apply { if (!agenciesComplete(rows)) put(AGENCIES_INCOMPLETE, true) }

    // The agency list drops blank names, so a row without one would leave the list looking complete.
    private fun agenciesComplete(rows: List<JsonNode>) = rows.all { text(it, "DLVPL_NM") != null }

    // Only announcement-level fields are kept, and free text can carry officers' contacts, so strings are redacted.
    private fun payload(
        first: JsonNode,
        rowCount: Int,
    ): String {
        val source = requireNotNull(first as? ObjectNode) { "row is not an object" }
        val copy = source.deepCopy().apply { ROW_FIELDS.forEach { remove(it) } }
        copy.properties().filter { (_, value) -> value.isString }.toList().forEach { (name, value) ->
            copy.put(name, Contacts.redact(value.asString()))
        }
        copy.put("rowCount", rowCount)
        return copy.toString()
    }

    private fun distinct(
        rows: List<JsonNode>,
        field: String,
    ): List<String> = rows.mapNotNull { text(it, field) }.distinct().sorted()

    private fun text(
        row: JsonNode,
        field: String,
    ): String? = PlainText.orNull(row.path(field).asString(""))
}
