package app.gettruffle.domain.auth.entity

import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.Duration
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "user_session")
class UserSession(
    @Column(nullable = false, updatable = false)
    val userId: UUID,
    @Column(nullable = false, updatable = false)
    val tokenHash: ByteArray,
    @Column(nullable = false, updatable = false)
    val expiresAt: Instant,
    lastUsedAt: Instant,
) : BaseEntity() {
    @Column(nullable = false)
    var lastUsedAt: Instant = lastUsedAt
        protected set

    fun isActive(
        now: Instant,
        idleTimeout: Duration,
    ): Boolean = now.isBefore(expiresAt) && now.isBefore(lastUsedAt.plus(idleTimeout))

    fun touch(now: Instant) {
        lastUsedAt = now
    }
}
