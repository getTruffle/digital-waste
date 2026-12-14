package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.config.IngestionProperties
import org.slf4j.LoggerFactory
import org.springframework.core.retry.RetryException
import org.springframework.core.retry.RetryTemplate
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import tools.jackson.databind.json.JsonMapper
import java.time.DayOfWeek

class YouthCenterSource(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.YOUTH_CENTER

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // The whole list (4,000 policies in 2026-12) comes in pages of up to 500. Closed policies carry no dates, so they
    // would look open; they are not stored, only their ids go back to close a policy stored while it was open.
    override fun fetch(): SourceBatch {
        var calls = 0
        val drafts = mutableListOf<AnnouncementDraft>()
        val rejected = mutableListOf<String>()
        val closed = mutableListOf<String>()
        try {
            var page = 1
            while (true) {
                val result =
                    withRetry {
                        calls++
                        fetchPage(page)
                    }
                val (shut, listed) = result.items.partition { it.path("aplyPrdSeCd").asString("") == CLOSED }
                shut.mapNotNullTo(closed) { node ->
                    node
                        .path("plcyNo")
                        .asString("")
                        .trim()
                        .ifEmpty { null }
                }
                listed
                    .forEach { node ->
                        try {
                            drafts += YouthCenterNormalizer.normalize(node, json)
                        } catch (e: RuntimeException) {
                            val externalId = node.path("plcyNo").asString("?")
                            rejected += externalId
                            log.warn(
                                "YouthCenter item rejected: externalId={} reason={}",
                                externalId,
                                e.javaClass.simpleName,
                            )
                        }
                    }
                warnShortPage(log, source, page, result.items.size, settings.pageSize, result.totalCount)
                // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
                if (page * settings.pageSize >= result.totalCount || result.items.isEmpty()) break
                page++
                if (page > settings.maxPages) throw SourceFetchException("YouthCenter has too many pages")
            }
        } catch (e: SourceFetchException) {
            throw e.afterCalls(calls)
        }
        return SourceBatch(drafts, rejected, calls, closedIds = closed)
    }

    private fun fetchPage(page: Int): YouthCenterPage {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri { builder ->
                        builder
                            .path(OPERATION)
                            .queryParam("apiKeyNm", "{apiKey}")
                            .queryParam("pageType", LIST)
                            .queryParam("rtnType", "json")
                            .queryParam("pageNum", page)
                            .queryParam("pageSize", settings.pageSize)
                            .build(mapOf("apiKey" to settings.apiKey))
                    }.exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException("YouthCenter request failed: ${e.javaClass.simpleName}", retryable = true)
            }
        return YouthCenterResponse.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("YouthCenter retry failed")
            log.warn("YouthCenter call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    companion object {
        const val OPERATION = "/go/ythip/getPlcy"
        const val LIST = "1"

        // Application period codes: 0057001 dated, 0057002 rolling, 0057003 closed.
        const val CLOSED = "0057003"
    }
}
