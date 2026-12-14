package app.gettruffle.domain.auth.dto

import app.gettruffle.domain.user.dto.EmailAddress
import app.gettruffle.domain.user.dto.MeResponse
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant

data class MagicLinkRequest(
    @field:NotBlank
    @field:Size(max = EmailAddress.MAX_LENGTH)
    val email: String,
) {
    override fun toString() = "MagicLinkRequest(***)"
}

// The same answer whether or not the address has an account.
data class MagicLinkResponse(
    val email: String,
    val resendAfterSeconds: Long,
    val expiresInSeconds: Long,
) {
    override fun toString() = "MagicLinkResponse(resendAfterSeconds=$resendAfterSeconds)"
}

// Only read for a new account; an existing member signs in with the token alone.
data class SignUpConsents(
    val ageConfirmed14Plus: Boolean,
    val termsAgreed: Boolean,
    val privacyAgreed: Boolean,
    // Optional, unticked by default: tailored announcement mail.
    val notificationMailAgreed: Boolean = false,
) {
    val complete: Boolean get() = ageConfirmed14Plus && termsAgreed && privacyAgreed
}

data class SignInRequest(
    @field:NotBlank
    @field:Size(max = 128)
    val token: String,
    val consents: SignUpConsents? = null,
) {
    override fun toString() = "SignInRequest(***)"
}

data class SessionResponse(
    val user: MeResponse,
    val expiresAt: Instant,
    val isNewUser: Boolean,
)

class IssuedSession(
    val token: String,
    val expiresAt: Instant,
) {
    override fun toString() = "IssuedSession(expiresAt=$expiresAt)"
}

class SignedIn(
    val session: IssuedSession,
    val response: SessionResponse,
)
