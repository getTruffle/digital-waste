package app.gettruffle.domain.auth.repository

import app.gettruffle.domain.auth.entity.UserSession
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface UserSessionRepository : JpaRepository<UserSession, UUID> {
    fun findByTokenHash(tokenHash: ByteArray): UserSession?

    @Modifying
    @Query(
        value = """
            delete from user_session
            where id in (
                select id from user_session where expires_at <= :now or last_used_at <= :idleCutoff limit :limit
            )
        """,
        nativeQuery = true,
    )
    fun deleteInactive(
        now: Instant,
        idleCutoff: Instant,
        limit: Int,
    ): Int
}
