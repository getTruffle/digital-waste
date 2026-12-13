package app.gettruffle.domain.user.dto

import app.gettruffle.domain.eligibility.dto.AgeBand
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Region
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
        private val FORMAT = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

        fun parse(raw: String): EmailAddress? =
            raw
                .trim()
                .lowercase()
                .takeIf { it.length <= MAX_LENGTH && FORMAT.matches(it) }
                ?.let(::EmailAddress)
    }
}

// BLOCKED stops all mail to an address (bounces, complaints) until an operator clears it.
enum class MailStatus {
    ACTIVE,
    BLOCKED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class ConsentType {
    AGE_14_PLUS,
    TERMS,
    PRIVACY,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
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
)

data class ProfileResponse(
    val ageBand: AgeBand?,
    val region: Region?,
    val startupStage: StartupStage?,
    val interests: List<InterestField>,
)

data class UpdateNotificationSettingsRequest(
    val digest: Boolean,
    val reminder: Boolean,
)

data class NotificationSettingsResponse(
    val digest: Boolean,
    val reminder: Boolean,
)
