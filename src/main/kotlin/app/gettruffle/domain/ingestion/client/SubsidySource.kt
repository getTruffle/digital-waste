package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.global.common.time.todayInSeoul
import org.slf4j.LoggerFactory
import org.springframework.core.retry.RetryException
import org.springframework.core.retry.RetryTemplate
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class SubsidySource(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
    private val clock: Clock,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.SUBSIDY

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // Each run reads only recently updated announcements, so a quiet day legitimately returns nothing.
    override val incremental: Boolean = true

    // Owner decision (2026-12-13): no backfill. The feed holds every sub-project of a business year (212,451 rows for
    // 2026) and announcements can only be filtered by their exact update day, so a run reads the last few days for last
    // year, this year and the next. Last year keeps updates to a running programme (an extended deadline) and the
    // last days of December coming in after New Year.
    override fun fetch(): SourceBatch {
        var calls = 0
        val rows = mutableListOf<JsonNode>()
        val today = clock.todayInSeoul()
        try {
            (today.year - 1..today.year + 1).forEach { year ->
                (0L until LOOKBACK_DAYS).map { today.minusDays(it) }.forEach { day ->
                    rows += if (year < today.year) lateEdits(year, day) { calls++ } else fetchDay(year, day) { calls++ }
                }
            }
        } catch (e: SourceFetchException) {
            throw e.afterCalls(calls)
        }
        val batch = SubsidyNormalizer.normalizeAll(rows, json)
        batch.rejectedIds.forEach { log.warn("Subsidy announcement rejected: externalId={}", it) }
        return SourceBatch(batch.drafts, batch.rejectedIds, calls, scanned = rows.size)
    }

    // Last year only carries late edits (an extended deadline), so a day there that keeps failing or has too many pages
    // is logged and skipped rather than holding back this year's announcements. A refused key is no year's own: it fails.
    private fun lateEdits(
        year: Int,
        day: LocalDate,
        onCall: () -> Unit,
    ): List<JsonNode> =
        try {
            fetchDay(year, day, onCall)
        } catch (e: SourceFetchException) {
            if (!e.retryable && e.message != TOO_MANY_PAGES) throw e
            log.warn("Subsidy skipped business year {} updated {}: {}", year, day, e.message)
            emptyList()
        }

    private fun fetchDay(
        year: Int,
        day: LocalDate,
        onCall: () -> Unit,
    ): List<JsonNode> {
        val rows = mutableListOf<JsonNode>()
        var page = 1
        while (true) {
            val result =
                withRetry {
                    onCall()
                    fetchPage(year, day, page)
                }
            rows += result.items
            warnShortPage(log, source, page, result.items.size, settings.pageSize, result.totalCount)
            // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
            if (page * settings.pageSize >= result.totalCount || result.items.isEmpty()) return rows
            page++
            if (page > settings.maxPages) throw SourceFetchException(TOO_MANY_PAGES)
        }
    }

    private fun fetchPage(
        year: Int,
        day: LocalDate,
        page: Int,
    ): SubsidyPage {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri { builder ->
                        builder
                            .path(OPERATION)
                            .queryParam("serviceKey", "{serviceKey}")
                            .queryParam("pageNo", page)
                            .queryParam("numOfRows", settings.pageSize)
                            .queryParam("resultType", "JSON")
                            .queryParam("bsnsyear", year)
                            .queryParam("pblanc_updt_dt", day.format(DateTimeFormatter.BASIC_ISO_DATE))
                            .build(mapOf("serviceKey" to settings.apiKey))
                    }.exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException("Subsidy request failed: ${e.javaClass.simpleName}", retryable = true)
            }
        return SubsidyResponse.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("Subsidy retry failed")
            log.warn("Subsidy call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    companion object {
        const val OPERATION = "/T_OPD_ASBS_PBNS_UNITY"

        // Today and the two days before, so one missed daily run leaves no gap.
        const val LOOKBACK_DAYS = 3L

        private const val TOO_MANY_PAGES = "Subsidy has too many pages"
    }
}
