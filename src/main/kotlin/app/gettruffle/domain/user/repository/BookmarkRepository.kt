package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.Bookmark
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface BookmarkRepository : JpaRepository<Bookmark, UUID> {
    fun existsByUserIdAndAnnouncementId(
        userId: UUID,
        announcementId: UUID,
    ): Boolean

    fun countByUserId(userId: UUID): Long

    fun findAllByUserIdOrderByCreatedAtDescIdDesc(
        userId: UUID,
        pageable: Pageable,
    ): Page<Bookmark>

    // A second save of the same announcement, even a concurrent one, is a no-op rather than a constraint error.
    @Modifying
    @Query(
        value = """
            insert into bookmark (id, user_id, announcement_id, created_at, updated_at)
            values (:id, :userId, :announcementId, :now, :now)
            on conflict (user_id, announcement_id) do nothing
        """,
        nativeQuery = true,
    )
    fun insertIfAbsent(
        id: UUID,
        userId: UUID,
        announcementId: UUID,
        now: Instant,
    ): Int

    @Modifying
    @Query("delete from Bookmark b where b.userId = :userId and b.announcementId = :announcementId")
    fun deleteOne(
        userId: UUID,
        announcementId: UUID,
    ): Int
}
