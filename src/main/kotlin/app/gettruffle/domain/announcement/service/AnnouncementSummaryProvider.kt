package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.ProvidedSummary
import java.util.UUID

// Implemented by analysis: the latest usable AI summary per announcement, so public responses can carry it without
// this domain depending on analysis. Announcements without one are simply absent from the map.
fun interface AnnouncementSummaryProvider {
    fun summaries(announcementIds: Collection<UUID>): Map<UUID, ProvidedSummary>
}
