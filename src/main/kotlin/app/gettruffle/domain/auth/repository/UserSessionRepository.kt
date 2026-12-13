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
    @Query("delete from UserSession s where s.expiresAt <= :now or s.lastUsedAt <= :idleCutoff")
    fun deleteInactive(
        now: Instant,
        idleCutoff: Instant,
    ): Int
}
