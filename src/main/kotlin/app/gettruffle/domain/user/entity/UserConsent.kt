package app.gettruffle.domain.user.entity

import app.gettruffle.domain.user.dto.ConsentType
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

// One row per agreement: which document version was agreed to and when.
@Entity
@Table(name = "user_consent")
class UserConsent(
    @Column(nullable = false, updatable = false)
    val userId: UUID,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    val type: ConsentType,
    @Column(nullable = false, updatable = false, length = 20)
    val documentVersion: String,
    @Column(nullable = false, updatable = false)
    val agreedAt: Instant,
) : BaseEntity()
