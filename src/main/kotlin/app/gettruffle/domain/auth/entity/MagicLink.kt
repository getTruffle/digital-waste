package app.gettruffle.domain.auth.entity

import app.gettruffle.domain.user.dto.EmailAddress
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.Instant

// Used and closed links are marked by conditional updates in the repository, never through this entity.
@Entity
@Table(name = "magic_link")
class MagicLink(
    @Column(nullable = false, updatable = false, length = EmailAddress.MAX_LENGTH)
    val email: String,
    @Column(nullable = false, updatable = false)
    val tokenHash: ByteArray,
    @Column(nullable = false, updatable = false)
    val expiresAt: Instant,
) : BaseEntity() {
    @Column(insertable = false, updatable = false)
    val usedAt: Instant? = null

    @Column(insertable = false, updatable = false)
    val closedAt: Instant? = null

    fun isOpen(): Boolean = usedAt == null && closedAt == null

    fun isExpired(now: Instant): Boolean = !now.isBefore(expiresAt)
}
