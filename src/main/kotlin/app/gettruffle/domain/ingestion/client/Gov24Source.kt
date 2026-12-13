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
                Gov24Operation.entries.associateWith { operation -> fetchAll(operation) { calls++ } }
            } catch (e: SourceFetchException) {
                throw e.afterCalls(calls)
            }
        val batch =
            Gov24Normalizer.normalizeAll(
                lists.getValue(Gov24Operation.SERVICES),
                lists.getValue(Gov24Operation.DETAILS),
                lists.getValue(Gov24Operation.CONDITIONS),
                json,
            )
        batch.rejected.forEach { log.warn("Gov24 service rejected: id={} reason={}", it.serviceId, it.reason) }
        return SourceBatch(batch.drafts, batch.rejected.map { it.serviceId }, calls)
    }

    private fun fetchAll(
        operation: Gov24Operation,
        onCall: () -> Unit,
    ): List<JsonNode> {
        val items = mutableListOf<JsonNode>()
        var page = 1
        while (true) {
            val result =
                withRetry {
                    onCall()
                    fetchPage(operation, page)
                }
            items += result.items
            if (result.items.size < settings.pageSize || page * settings.pageSize >= result.totalCount) return items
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
}
