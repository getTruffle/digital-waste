package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.service.KoreanDates
import app.gettruffle.domain.ingestion.service.PlainText
import app.gettruffle.global.common.text.Contacts
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import tools.jackson.databind.node.ObjectNode
import java.time.DateTimeException
import java.time.LocalDate

data class Gov24Batch(
    val drafts: List<AnnouncementDraft>,
    val rejected: List<Gov24Rejection>,
)

data class Gov24Rejection(
    val serviceId: String,
    val reason: String,
)

object Gov24Normalizer {
    private const val HINTS_SCHEMA_VERSION = 1
    private const val RANGE = "~"
    private val WEEKDAY = Regex("""\s*\([월화수목금토일]\)""")

    private val LEADING_FULL = Regex("""^(\d{4})\.\s*(\d{1,2})\.\s*(\d{1,2})\.?""")

    // A two-digit year may come without its apostrophe ("26.12.11."), but three numbers whose last one is an hour
    // ("04.24. 18:00", or an hour word after the third) are a month, a day and a time, not 2004 or 2011.
    private val LEADING_SHORT = Regex("""^(['’‘])?(\d{2})\.\s*(\d{1,2})\.\s*(\d{1,2})(?!\d|\s*:|\s*시(?!작|행))\.?""")
    private val LEADING_MONTH_DAY = Regex("""^(\d{1,2})\.\s*(\d{1,2})\.?(?!\d)""")
    private const val CENTURY = 2000
    private const val EARLIEST_SHORT_YEAR = 2020

    // Contact lines are unused and may name the officer in charge; view counts would churn the payload.
    private val DROPPED_SERVICE_FIELDS = listOf("전화문의", "부서명", "조회수")

    // The detail repeats the list's text and its contact and longer application lines are mostly officers' contacts,
    // so only the fields the list lacks are kept. Free text elsewhere can still hold contacts and is redacted.
    private val KEPT_DETAIL_FIELDS =
        listOf(
            "서비스목적",
            "구비서류",
            "온라인신청사이트URL",
            "접수기관명",
            "법령",
            "자치법규",
            "행정규칙",
            "공무원확인구비서류",
            "본인확인필요구비서류",
        )

    // The three lists share service ids. Services outside Truffle's scope are skipped, not counted as failures.
    fun normalizeAll(
        services: List<JsonNode>,
        details: List<JsonNode>,
        conditions: List<JsonNode>,
        json: JsonMapper,
    ): Gov24Batch {
        val detailById = details.associateBy { it.path(Gov24Response.SERVICE_ID).asString("") }
        val conditionsById = conditions.associateBy { it.path(Gov24Response.SERVICE_ID).asString("") }
        val drafts = mutableListOf<AnnouncementDraft>()
        val rejected = mutableListOf<Gov24Rejection>()
        services.forEach { service ->
            val id = service.path(Gov24Response.SERVICE_ID).asString("")
            val condition = conditionsById[id]
            if (!Gov24Scope.includes(service, condition)) return@forEach
            try {
                drafts += normalize(service, detailById[id], condition, json)
            } catch (e: RuntimeException) {
                rejected += Gov24Rejection(id.ifEmpty { "?" }, e.javaClass.simpleName)
            }
        }
        return Gov24Batch(drafts, rejected)
    }

    // Throws IllegalArgumentException when the service cannot become a valid announcement; the run counts it as failed.
    fun normalize(
        serviceNode: JsonNode,
        detailNode: JsonNode?,
        conditionsNode: JsonNode?,
        json: JsonMapper,
    ): AnnouncementDraft {
        val service = json.treeToValue(serviceNode, Gov24Service::class.java)
        val detail = detailNode?.let { json.treeToValue(it, Gov24Detail::class.java) }
        val externalId = service.id?.trim().orEmpty()
        require(externalId.isNotEmpty()) { "서비스ID is missing" }
        val period = period(service.deadline)
        return AnnouncementDraft(
            source = Source.GOV24,
            externalId = externalId,
            title = PlainText.of(service.name),
            organization = PlainText.orNull(service.agency),
            category = PlainText.orNull(service.field),
            applyStartDate = period.start,
            applyEndDate = period.end,
            rolling = period.rolling,
            originalUrl = originalUrl(service.detailUrl, externalId),
            bodyText = body(service, detail),
            sourceHints = hints(service, conditionsNode),
            rawPayload = payload(serviceNode, detailNode, conditionsNode, json),
        )
    }

    private data class Period(
        val start: LocalDate?,
        val end: LocalDate?,
        val rolling: Boolean,
    )

    // The deadline is free text, sometimes with weekdays after the dates. A dated range wins, open-until-filled wording
    // is rolling, and anything else stays undated with the original text kept in the hints.
    private fun period(raw: String?): Period {
        val text = WEEKDAY.replace(PlainText.of(raw), "")
        if (RANGE in text) {
            val parts = text.split(RANGE, limit = 2).map { it.trim() }
            val start = KoreanDates.parse(parts[0]) ?: leadingDate(parts[0], null)
            val end = KoreanDates.parse(parts[1]) ?: leadingDate(parts[1], start)
            // A reversed range is a typo in the source; the service is kept undated rather than dropped.
            if (start != null && end != null && start > end) return Period(null, null, rolling = false)
            if (start != null || end != null) {
                return Period(start, end, rolling = end == null && KoreanDates.isRolling(parts[1]))
            }
        }
        return Period(null, null, rolling = KoreanDates.isRolling(text))
    }

    // "'26.12.11.", "2026. 2. 2.", or "11. 30." after a start with its year, each possibly followed by a note in
    // brackets or a time. An end without a year takes the start's year (the next year when that would run backwards).
    private fun leadingDate(
        raw: String,
        start: LocalDate?,
    ): LocalDate? {
        LEADING_FULL.find(raw)?.let { m ->
            val (year, month, day) = m.destructured
            return date(year.toInt(), month.toInt(), day.toInt())
        }
        LEADING_SHORT.find(raw)?.let { m ->
            val (apostrophe, short, month, day) = m.destructured
            val year = CENTURY + short.toInt()
            // Without its apostrophe a two-digit year must sit next to the start's year (or be recent): "11.05.18" is
            // more likely a month, a day and an hour than 2011.
            val plausible =
                apostrophe.isNotEmpty() ||
                    (start?.let { kotlin.math.abs(year - it.year) <= 1 } ?: (year >= EARLIEST_SHORT_YEAR))
            if (plausible) date(year, month.toInt(), day.toInt())?.let { return it }
        }
        if (start == null) return null
        val m = LEADING_MONTH_DAY.find(raw) ?: return null
        val (month, day) = m.destructured
        val sameYear = date(start.year, month.toInt(), day.toInt()) ?: return null
        // Only an autumn start running into the new year rolls over ("2026. 11. 1.~2. 28."); "3. 10. ~ 3. 2." is a typo,
        // left backwards so the range is dropped like any other reversed one.
        val rolls = sameYear < start && start.monthValue >= 10 && month.toInt() <= 3
        return if (rolls) date(start.year + 1, month.toInt(), day.toInt()) else sameYear
    }

    private fun date(
        year: Int,
        month: Int,
        day: Int,
    ): LocalDate? =
        try {
            LocalDate.of(year, month, day)
        } catch (_: DateTimeException) {
            null
        }

    private fun originalUrl(
        detailUrl: String?,
        externalId: String,
    ): String {
        val candidate = detailUrl?.trim().orEmpty()
        return if (Source.GOV24.isOfficialUrl(candidate)) candidate else Source.GOV24.originalUrl(externalId)
    }

    private fun body(
        service: Gov24Service,
        detail: Gov24Detail?,
    ): String =
        listOf(
            "서비스 목적" to (detail?.purpose ?: service.purposeSummary),
            "지원 대상" to service.target,
            "선정 기준" to service.criteria,
            "지원 내용" to service.benefit,
            "신청 방법" to service.howToApply,
            "신청 기한" to service.deadline,
            "구비 서류" to detail?.documents,
        ).mapNotNull { (label, raw) -> PlainText.orNull(raw)?.let { "[$label]\n${Contacts.redact(it)}" } }
            .joinToString("\n\n")

    // Structured eligibility flags are kept verbatim (codes as the portal names them); only set flags are listed.
    // The online application link is unverified and not a condition, so it stays in the payload only.
    private fun hints(
        service: Gov24Service,
        conditions: JsonNode?,
    ): Map<String, Any?> =
        linkedMapOf(
            "schemaVersion" to HINTS_SCHEMA_VERSION,
            "지원유형" to service.supportType,
            "사용자구분" to service.userType,
            "소관기관코드" to service.agencyCode,
            "소관기관유형" to service.agencyType,
            "신청기한유형" to service.deadlineType,
            "신청기한" to service.deadline,
            "지원조건" to conditions?.let { flags(it) },
        )

    private fun flags(conditions: JsonNode): Map<String, Any?> =
        conditions
            .properties()
            .filter { (name, value) -> name.startsWith("JA") && !value.isNull && value.asString("").isNotBlank() }
            .associate { (name, value) -> name to if (value.isNumber) value.asInt() else value.asString() }

    private fun payload(
        service: JsonNode,
        detail: JsonNode?,
        conditions: JsonNode?,
        json: JsonMapper,
    ): String {
        val combined = json.createObjectNode()
        val kept = (service.deepCopy() as ObjectNode).apply { DROPPED_SERVICE_FIELDS.forEach { remove(it) } }
        combined.set("service", redacted(kept))
        detail?.let { node ->
            val keptDetail = json.createObjectNode()
            KEPT_DETAIL_FIELDS.filter { node.has(it) }.forEach { keptDetail.set(it, node.get(it)) }
            combined.set("detail", redacted(keptDetail))
        }
        conditions?.let { combined.set("conditions", it) }
        return combined.toString()
    }

    private fun redacted(node: ObjectNode): ObjectNode {
        node
            .properties()
            .filter { (_, value) -> value.isString }
            .map { (name, value) -> name to Contacts.redact(value.asString()) }
            .forEach { (name, text) -> node.put(name, text) }
        return node
    }
}
