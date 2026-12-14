package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import org.slf4j.Logger
import org.springframework.http.client.ClientHttpResponse
import java.time.DayOfWeek

interface AnnouncementSource {
    val source: Source
    val enabled: Boolean

    // Enabled and holding whatever credentials it needs.
    val configured: Boolean

    // Days the daily schedule runs this source; slow-moving datasets are fetched weekly.
    val runOn: Set<DayOfWeek> get() = DayOfWeek.entries.toSet()

    // An incremental source returns only recent changes, so an empty or small batch is normal and the volume guard
    // does not apply; upserts never remove anything either way.
    val incremental: Boolean get() = false

    fun fetch(): SourceBatch
}

// Scanned is what an incremental source read before its scope filter; null when the source does not report it.
// Closed ids are items the source lists as closed without dates, to close what is already stored.
data class SourceBatch(
    val drafts: List<AnnouncementDraft>,
    val rejectedIds: List<String>,
    val apiCalls: Int,
    val scanned: Int? = null,
    val closedIds: List<String> = emptyList(),
) {
    val fetched: Int get() = drafts.size + rejectedIds.size
}

// data.go.kr omits the charset on some responses, and the HTTP default (ISO-8859-1) would garble Korean text.
internal fun utf8Body(response: ClientHttpResponse): String = String(response.body.readAllBytes(), Charsets.UTF_8)

// Messages are written by us and never quote request URLs, which carry the service key.
class SourceFetchException(
    message: String,
    val retryable: Boolean = false,
    val apiCalls: Int = 0,
) : RuntimeException(message) {
    fun afterCalls(calls: Int) = SourceFetchException(message.orEmpty(), retryable, calls)
}

// Paging goes on past a short page that comes before the total, so a feed that quietly shrank its pages is logged
// rather than hidden.
internal fun warnShortPage(
    log: Logger,
    source: Source,
    page: Int,
    items: Int,
    pageSize: Int,
    total: Int,
) {
    if (items in 1 until pageSize && page * pageSize < total) {
        log.warn("Short page before the total: source={} page={} items={} total={}", source, page, items, total)
    }
}
