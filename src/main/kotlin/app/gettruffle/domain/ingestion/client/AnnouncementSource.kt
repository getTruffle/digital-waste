package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source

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

// Messages are written by us and never quote request URLs, which carry the service key.
class SourceFetchException(
    message: String,
    val retryable: Boolean = false,
    val apiCalls: Int = 0,
) : RuntimeException(message) {
    fun afterCalls(calls: Int) = SourceFetchException(message.orEmpty(), retryable, calls)
}
