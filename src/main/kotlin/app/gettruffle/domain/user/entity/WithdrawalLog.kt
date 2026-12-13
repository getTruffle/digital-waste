package app.gettruffle.domain.user.entity

import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

// The id of a deleted account (no email), kept so a restored backup can be cleaned again.
@Entity
@Table(name = "withdrawal_log")
class WithdrawalLog(
    @Column(nullable = false, updatable = false)
    val userId: UUID,
    @Column(nullable = false, updatable = false)
    val deletedAt: Instant,
) : BaseEntity()
