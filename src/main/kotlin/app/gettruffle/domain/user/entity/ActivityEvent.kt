package app.gettruffle.domain.user.entity

import app.gettruffle.domain.user.dto.ActivityType
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import java.time.Instant

// A sign-up or withdrawal for counts only; it never points at a person.
@Entity
@Table(name = "activity_event")
class ActivityEvent(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    val type: ActivityType,
    @Column(nullable = false, updatable = false)
    val occurredAt: Instant,
) : BaseEntity()
