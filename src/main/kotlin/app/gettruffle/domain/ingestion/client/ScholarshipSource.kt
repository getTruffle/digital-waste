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

class ScholarshipSource(
    private val rest: RestClient,
    private val settings: IngestionProperties.SourceSettings,
    private val retry: RetryTemplate,
    private val json: JsonMapper,
) : AnnouncementSource {
    private val log = LoggerFactory.getLogger(javaClass)

    override val source = Source.KOSAF_SCHOLARSHIP

    override val enabled: Boolean get() = settings.enabled

    override val configured: Boolean get() = settings.configured

    override val runOn: Set<DayOfWeek> get() = settings.runOn

    // Both datasets list past and future recruitment rounds; status is computed from the dates like any other source.
    override fun fetch(): SourceBatch {
        var calls = 0
        val drafts = mutableListOf<AnnouncementDraft>()
        val rejected = mutableListOf<String>()
        try {
            ScholarshipDataset.entries.forEach { dataset ->
                val endpoint =
                    withRetry {
                        calls++
                        latestEndpoint(dataset)
                    }
                var page = 1
                while (true) {
                    val result =
                        withRetry {
                            calls++
                            fetchPage(endpoint, page)
                        }
                    result.items.forEach { node ->
                        try {
                            drafts += ScholarshipNormalizer.normalize(node, dataset, json)
                        } catch (e: RuntimeException) {
                            val row = "${dataset.idPrefix}#${node.path("번호").asString("?")}"
                            rejected += row
                            log.warn("Scholarship item rejected: row={} reason={}", row, e.javaClass.simpleName)
                        }
                    }
                    warnShortPage(log, source, page, result.items.size, settings.pageSize, result.totalCount)
                    // A short page before the total is a gap, not the end, so paging goes on; an empty one ends it.
                    if (page * settings.pageSize >= result.totalCount || result.items.isEmpty()) break
                    page++
                    if (page > settings.maxPages) throw SourceFetchException("Scholarship has too many pages")
                }
            }
        } catch (e: SourceFetchException) {
            throw e.afterCalls(calls)
        }
        return SourceBatch(drafts, rejected, calls)
    }

    private fun latestEndpoint(dataset: ScholarshipDataset): String {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri("$SPEC_URL?namespace=${dataset.namespace}")
                    .exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException(
                    "Scholarship spec request failed: ${e.javaClass.simpleName}",
                    retryable = true,
                )
            }
        if (status !in 200..299) throw SourceFetchException("Scholarship spec HTTP $status", retryable = status >= 500)
        return ScholarshipResponse.latestEndpoint(json, dataset.namespace, body)
    }

    private fun fetchPage(
        endpoint: String,
        page: Int,
    ): ScholarshipPage {
        val (status, body) =
            try {
                rest
                    .get()
                    .uri { builder ->
                        builder
                            .path(endpoint)
                            .queryParam("serviceKey", "{serviceKey}")
                            .queryParam("returnType", "JSON")
                            .queryParam("page", page)
                            .queryParam("perPage", settings.pageSize)
                            .build(mapOf("serviceKey" to settings.apiKey))
                    }.exchange { _, response -> response.statusCode.value() to utf8Body(response) }
            } catch (e: RestClientException) {
                throw SourceFetchException("Scholarship request failed: ${e.javaClass.simpleName}", retryable = true)
            }
        return ScholarshipResponse.parse(json, status, body)
    }

    private fun <T : Any> withRetry(call: () -> T): T =
        try {
            retry.execute { call() }
        } catch (e: RetryException) {
            val last = e.cause as? SourceFetchException ?: throw SourceFetchException("Scholarship retry failed")
            log.warn("Scholarship call failed: {} (retryable={})", last.message, last.retryable)
            throw last
        }

    companion object {
        // The portal's public OpenAPI document; it needs no key and lists one endpoint per monthly file.
        const val SPEC_URL = "https://infuser.odcloud.kr/oas/docs"
    }
}
