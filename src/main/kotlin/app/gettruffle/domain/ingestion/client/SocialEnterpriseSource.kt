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

class SocialEnterpriseSource(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.SOCIAL_ENTERPRISE

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // The feed keeps closed announcements too (1,356 in 2026-12, 30 open) and pages hold at most 100, so a run reads
    // every page; status comes from the dates like any other source.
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
                        drafts += SocialEnterpriseNormalizer.normalize(node, json)
                    } catch (e: RuntimeException) {
                        val externalId = node.path("pbancKey").asString("?")
                        rejected += externalId
                        log.warn(
                            "Social enterprise item rejected: externalId={} reason={}",
                            externalId,
                            e.javaClass.simpleName,
                        )
                    }
                }
                warnShortPage(log, source, page, result.items.size, settings.pageSize, result.totalCount)
                // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
                if (page * settings.pageSize >= result.totalCount || result.items.isEmpty()) break
                page++
                if (page > settings.maxPages) throw SourceFetchException("Social enterprise has too many pages")
            }
        } catch (e: SourceFetchException) {
            throw e.afterCalls(calls)
        }
        return SourceBatch(drafts, rejected, calls)
    }

    private fun fetchPage(page: Int): SocialEnterprisePage {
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
                            .build(mapOf("serviceKey" to settings.apiKey))
                    }.exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException(
                    "Social enterprise request failed: ${e.javaClass.simpleName}",
                    retryable = true,
                )
            }
        return SocialEnterpriseResponse.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("Social enterprise retry failed")
            log.warn("Social enterprise call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    companion object {
        const val OPERATION = "/pmPbancList"
    }
}
