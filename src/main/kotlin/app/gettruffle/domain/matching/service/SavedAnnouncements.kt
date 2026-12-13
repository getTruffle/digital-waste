package app.gettruffle.domain.matching.service

import app.gettruffle.domain.announcement.service.Announcements
import app.gettruffle.domain.matching.dto.BookmarkResponse
import app.gettruffle.domain.user.service.Bookmarks
import app.gettruffle.global.common.response.PageResponse
import org.springframework.stereotype.Service
import java.util.UUID

// Bookmarks live in user; this joins them with announcements, which user may not depend on.
@Service
class SavedAnnouncements(
    private val bookmarks: Bookmarks,
    private val announcements: Announcements,
) {
    fun save(
        userId: UUID,
        announcementId: UUID,
    ) {
        announcements.requireExists(announcementId)
        bookmarks.add(userId, announcementId)
    }

    fun remove(
        userId: UUID,
        announcementId: UUID,
    ) = bookmarks.remove(userId, announcementId)

    fun page(
        userId: UUID,
        page: Int,
        size: Int,
    ): PageResponse<BookmarkResponse> {
        val saved = bookmarks.page(userId, page, size)
        val summaries = announcements.summaries(saved.content.map { it.announcementId })
        return PageResponse(
            items =
                saved.content.mapNotNull { entry ->
                    summaries[entry.announcementId]?.let { BookmarkResponse(it, entry.savedAt) }
                },
            page = saved.number,
            size = saved.size,
            totalItems = saved.totalElements,
            totalPages = saved.totalPages,
        )
    }
}
