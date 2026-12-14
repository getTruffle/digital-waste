package app.gettruffle.domain.user.dto

import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.Industry
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.MemberStatus
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.SchoolLevel
import app.gettruffle.domain.eligibility.dto.StartupStage
import com.fasterxml.jackson.annotation.JsonValue
import jakarta.validation.constraints.Size
import java.time.Instant
import java.util.UUID

@JvmInline
value class EmailAddress private constructor(
    val value: String,
) {
    companion object {
        const val MAX_LENGTH = 254

        // A bare addr-spec only: display names, comments and lists would make the stored address differ from the
        // mailbox that receives the mail, and would let one inbox dodge the per-address limits.
        private val FORMAT =
            Regex("^[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}$")

        fun parse(raw: String): EmailAddress? =
            raw
                .trim()
                .lowercase()
                .takeIf { it.length <= MAX_LENGTH && FORMAT.matches(it) }
                ?.let(::EmailAddress)
    }
}

// Anything but ACTIVE stops notification mail to the address (09 bounce and complaint handling).
enum class MailStatus {
    ACTIVE,
    BOUNCED,
    COMPLAINED,
    SUPPRESSED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class ConsentType {
    AGE_14_PLUS,
    TERMS,
    PRIVACY,

    // Optional: tailored announcement mail (digest and reminders). Only a member who ticks it starts with mail on.
    NOTIFICATION_MAIL,
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        // What every sign-up needs; an optional consent added later stays out of this set.
        val REQUIRED = setOf(AGE_14_PLUS, TERMS, PRIVACY)
        val OPTIONAL = setOf(NOTIFICATION_MAIL)
    }
}

enum class ActivityType {
    SIGN_UP,
    WITHDRAW,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

data class ConsentGrant(
    val type: ConsentType,
    val documentVersion: String,
)

data class MeResponse(
    val id: UUID,
    val email: String,
    val createdAt: Instant,
) {
    override fun toString() = "MeResponse(id=$id)"
}

// Every value may be empty; an empty value leaves the matching condition "check needed", never "ineligible".
data class UpdateProfileRequest(
    val ageBand: AgeBand?,
    val region: Region?,
    val startupStage: StartupStage?,
    @field:Size(max = 13)
    val interests: List<InterestField> = emptyList(),
    // Optional answers (owner decision 2026-12-14); empty leaves those conditions "check needed".
    @field:Size(max = 5)
    val statuses: List<MemberStatus> = emptyList(),
    val schoolLevel: SchoolLevel? = null,
    val industry: Industry? = null,
)

data class ProfileResponse(
    val ageBand: AgeBand?,
    val region: Region?,
    val startupStage: StartupStage?,
    val interests: List<InterestField>,
    val statuses: List<MemberStatus> = emptyList(),
    val schoolLevel: SchoolLevel? = null,
    val industry: Industry? = null,
)

data class SavedBookmark(
    val announcementId: UUID,
    val savedAt: Instant,
)

data class UpdateNotificationSettingsRequest(
    val digest: Boolean,
    val reminder: Boolean,
)

data class NotificationSettingsResponse(
    val digest: Boolean,
    val reminder: Boolean,
)
