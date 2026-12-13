package app.gettruffle.domain.user.entity

import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import java.util.UUID

@Entity
@Table(name = "user_interest")
class UserInterest(
    @Column(nullable = false, updatable = false)
    val userId: UUID,
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    val interest: InterestField,
) : BaseEntity()
