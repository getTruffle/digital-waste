package app.gettruffle.domain.user.entity

import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.user.dto.EmailAddress
import app.gettruffle.domain.user.dto.MailStatus
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "app_user")
class AppUser(
    @Column(nullable = false, updatable = false, length = EmailAddress.MAX_LENGTH)
    val email: String,
) : BaseEntity() {
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var ageBand: AgeBand? = null
        protected set

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var region: Region? = null
        protected set

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var startupStage: StartupStage? = null
        protected set

    // Matched announcements by mail are what members sign up for, so both start on; every mail can turn them off.
    @Column(nullable = false)
    var digestEnabled: Boolean = true
        protected set

    @Column(nullable = false)
    var reminderEnabled: Boolean = true
        protected set

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    var mailStatus: MailStatus = MailStatus.ACTIVE
        protected set

    var lastActiveAt: Instant? = null
        protected set

    fun updateProfile(
        ageBand: AgeBand?,
        region: Region?,
        startupStage: StartupStage?,
    ) {
        this.ageBand = ageBand
        this.region = region
        this.startupStage = startupStage
    }

    fun updateNotifications(
        digest: Boolean,
        reminder: Boolean,
    ) {
        digestEnabled = digest
        reminderEnabled = reminder
    }

    fun touch(at: Instant) {
        lastActiveAt = at
    }
}
