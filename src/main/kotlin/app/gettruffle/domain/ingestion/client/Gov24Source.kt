package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.config.IngestionProperties
import org.slf4j.LoggerFactory
import org.springframework.core.retry.RetryException
import org.springframework.core.retry.RetryTemplate
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.time.DayOfWeek

class Gov24Source(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.GOV24

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // Services, their details and their eligibility flags are three lists keyed by service id; each is read in full
    // because only a full set can be joined.
    override fun fetch(): SourceBatch {
        var calls = 0
        val lists =
            try {
                Gov24Operation.entries
                    .associateWith { operation ->
                        fetchAll(operation) { calls++ }
                    }.also(::requireComplete)
            } catch (e: SourceFetchException) {
                throw e.afterCalls(calls)
            }
        val batch =
            Gov24Normalizer.normalizeAll(
                lists.getValue(Gov24Operation.SERVICES).items,
                lists.getValue(Gov24Operation.DETAILS).items,
                lists.getValue(Gov24Operation.CONDITIONS).items,
                json,
            )
        batch.rejected.forEach { log.warn("Gov24 service rejected: id={} reason={}", it.serviceId, it.reason) }
        return SourceBatch(batch.drafts, batch.rejected.map { it.serviceId }, calls)
    }

    // A short detail or condition list would still pass the volume guard while blanking text and flags on every row,
    // so a partial set fails the whole run instead.
    private fun requireComplete(lists: Map<Gov24Operation, Gov24Page>) {
        lists.forEach { (operation, list) ->
            if (list.items.size != list.totalCount) {
                throw SourceFetchException("Gov24 ${operation.name} returned ${list.items.size} of ${list.totalCount}")
            }
        }
        val serviceIds = ids(lists.getValue(Gov24Operation.SERVICES))
        val unmatched =
            listOf(
                Gov24Operation.DETAILS,
                Gov24Operation.CONDITIONS,
            ).maxOf { (serviceIds - ids(lists.getValue(it))).size }
        if (unmatched * PERCENT > serviceIds.size * MAX_UNMATCHED_PERCENT) {
            throw SourceFetchException("Gov24 lists do not match: $unmatched services lack details or conditions")
        }
    }

    private fun ids(list: Gov24Page): Set<String> =
        list.items.mapTo(HashSet()) { it.path(Gov24Response.SERVICE_ID).asString("") }

    private fun fetchAll(
        operation: Gov24Operation,
        onCall: () -> Unit,
    ): Gov24Page {
        val items = mutableListOf<JsonNode>()
        var page = 1
        while (true) {
            val result =
                withRetry {
                    onCall()
                    fetchPage(operation, page)
                }
            items += result.items
            warnShortPage(log, source, page, result.items.size, settings.pageSize, result.totalCount)
            // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
            if (page * settings.pageSize >= result.totalCount || result.items.isEmpty()) {
                return Gov24Page(result.totalCount, items)
            }
            page++
            if (page > settings.maxPages) throw SourceFetchException("Gov24 ${operation.name} has too many pages")
        }
    }

    private fun fetchPage(
        operation: Gov24Operation,
        page: Int,
    ): Gov24Page {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri { builder ->
                        builder
                            .path(operation.path)
                            .queryParam("serviceKey", "{serviceKey}")
                            .queryParam("returnType", "JSON")
                            .queryParam("page", page)
                            .queryParam("perPage", settings.pageSize)
                            .build(mapOf("serviceKey" to settings.apiKey))
                    }.exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException("Gov24 request failed: ${e.javaClass.simpleName}", retryable = true)
            }
        return Gov24Response.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("Gov24 retry failed")
            log.warn("Gov24 call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    private companion object {
        const val PERCENT = 100
        const val MAX_UNMATCHED_PERCENT = 1
    }
}
