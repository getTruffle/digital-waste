package app.gettruffle.domain.user.entity

import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.Industry
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.SchoolLevel
import app.gettruffle.domain.eligibility.dto.StartupStage
import app.gettruffle.domain.user.dto.EmailAddress
import app.gettruffle.domain.user.dto.MailStatus
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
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

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(nullable = false, columnDefinition = "varchar(20)[]")
    var statuses: List<String> = emptyList()
        protected set

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    var schoolLevel: SchoolLevel? = null
        protected set

    @Enumerated(EnumType.STRING)
    @Column(length = 30)
    var industry: Industry? = null
        protected set

    // Off until the member agrees to tailored mail (opt-in, owner decision 2026-12-15), so no path that creates a member
    // can start mail without consent; every mail can turn them off again.
    @Column(nullable = false)
    var digestEnabled: Boolean = false
        protected set

    @Column(nullable = false)
    var reminderEnabled: Boolean = false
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
        statuses: Set<MemberStatus>,
        schoolLevel: SchoolLevel?,
        industry: Industry?,
    ) {
        this.ageBand = ageBand
        this.region = region
        this.startupStage = startupStage
        this.statuses = statuses.sortedBy { it.ordinal }.map { it.name }
        this.schoolLevel = schoolLevel
        this.industry = industry
    }

    fun memberStatuses(): Set<MemberStatus> =
        statuses
            .mapNotNull { name ->
                MemberStatus.entries.find {
                    it.name == name
                }
            }.toSet()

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
