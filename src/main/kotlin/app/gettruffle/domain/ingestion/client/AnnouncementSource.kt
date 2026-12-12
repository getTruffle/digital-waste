package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import org.springframework.http.client.ClientHttpResponse

interface AnnouncementSource {
    val source: Source
    val enabled: Boolean

    // Enabled and holding whatever credentials it needs.
    val configured: Boolean

    fun fetch(): SourceBatch
}

data class SourceBatch(
    val drafts: List<AnnouncementDraft>,
    val rejectedIds: List<String>,
    val apiCalls: Int,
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
