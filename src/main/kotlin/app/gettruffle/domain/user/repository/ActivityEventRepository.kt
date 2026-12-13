package app.gettruffle.domain.user.repository

import app.gettruffle.domain.user.entity.ActivityEvent
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface ActivityEventRepository : JpaRepository<ActivityEvent, UUID> {
    @Modifying
    @Query(
        value = """
            delete from activity_event
            where id in (select id from activity_event where occurred_at < :cutoff limit :limit)
        """,
        nativeQuery = true,
    )
    fun deleteOccurredBefore(
        cutoff: Instant,
        limit: Int,
    ): Int
}
