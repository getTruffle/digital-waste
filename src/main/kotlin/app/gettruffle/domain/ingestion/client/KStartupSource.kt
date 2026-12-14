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

class KStartupSource(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.K_STARTUP

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // Only announcements still recruiting are requested; closing is decided by date, never by absence.
    override fun fetch(): SourceBatch {
        var calls = 0
        val drafts = mutableListOf<AnnouncementDraft>()
        val rejected = mutableListOf<String>()
        try {
            var page = 1
            while (true) {
                val result =
                    withRetry {
                        calls++
                        fetchPage(page)
                    }
                result.items.forEach { node ->
                    try {
                        drafts += KStartupNormalizer.normalize(node, json)
                    } catch (e: RuntimeException) {
                        val externalId = node.path("pbanc_sn").asString("?")
                        rejected += externalId
                        log.warn("K-Startup item rejected: externalId={} reason={}", externalId, e.javaClass.simpleName)
                    }
                }
                warnShortPage(log, source, page, result.items.size, settings.pageSize, result.matchCount)
                // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
                if (page * settings.pageSize >= result.matchCount || result.items.isEmpty()) break
                if (++page >
                    settings.maxPages
                ) {
                    throw SourceFetchException("K-Startup has more than ${settings.maxPages} pages")
                }
            }
        } catch (e: SourceFetchException) {
            throw e.afterCalls(calls)
        }
        return SourceBatch(drafts, rejected, calls)
    }

    private fun fetchPage(page: Int): KStartupPage {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri { builder ->
                        builder
                            .path(OPERATION)
                            .queryParam("serviceKey", "{serviceKey}")
                            .queryParam("returnType", "json")
                            .queryParam("page", page)
                            .queryParam("perPage", settings.pageSize)
                            .queryParam(RECRUITING_FILTER, "Y")
                            .build(mapOf("serviceKey" to settings.apiKey))
                    }.exchange { _, response ->
                        response.statusCode.value() to
                            utf8Body(response)
                    }
            } catch (e: RestClientException) {
                throw SourceFetchException("K-Startup request failed: ${e.javaClass.simpleName}", retryable = true)
            }
        return KStartupResponse.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("K-Startup retry failed")
            log.warn("K-Startup call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    companion object {
        const val OPERATION = "/getAnnouncementInformation02"
        const val RECRUITING_FILTER = "cond[rcrt_prgs_yn::EQ]"
    }
}
