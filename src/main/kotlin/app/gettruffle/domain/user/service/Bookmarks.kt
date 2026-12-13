package app.gettruffle.domain.user.service

import app.gettruffle.domain.user.dto.SavedBookmark
import app.gettruffle.domain.user.exception.UserErrorCode
import app.gettruffle.domain.user.repository.BookmarkRepository
import app.gettruffle.global.error.BusinessException
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.UUID

// Stores which announcements a member saved. Whether an announcement exists is checked by the caller (matching),
// since this domain does not depend on announcement.
@Service
class Bookmarks(
    private val bookmarks: BookmarkRepository,
    private val clock: Clock,
) {
    @Transactional
    fun add(
        userId: UUID,
        announcementId: UUID,
    ) {
        if (bookmarks.existsByUserIdAndAnnouncementId(userId, announcementId)) return
        if (bookmarks.countByUserId(userId) >= LIMIT) throw BusinessException(UserErrorCode.BOOKMARK_LIMIT_REACHED)
        bookmarks.insertIfAbsent(
            UuidVersion7Strategy.INSTANCE.generateUuid(null),
            userId,
            announcementId,
            clock.instant(),
        )
    }

    @Transactional
    fun remove(
        userId: UUID,
        announcementId: UUID,
    ) {
        if (bookmarks.deleteOne(userId, announcementId) == 0) throw BusinessException(UserErrorCode.BOOKMARK_NOT_FOUND)
    }

    @Transactional(readOnly = true)
    fun page(
        userId: UUID,
        page: Int,
        size: Int,
    ): Page<SavedBookmark> =
        bookmarks
            .findAllByUserIdOrderByCreatedAtDescIdDesc(userId, PageRequest.of(page, size))
            .map { SavedBookmark(it.announcementId, checkNotNull(it.createdAt)) }

    @Transactional(readOnly = true)
    fun isSaved(
        userId: UUID,
        announcementId: UUID,
    ): Boolean = bookmarks.existsByUserIdAndAnnouncementId(userId, announcementId)

    companion object {
        const val LIMIT = 200
    }
}
