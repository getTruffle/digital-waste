package app.gettruffle.domain.auth.exception

import app.gettruffle.global.error.ErrorCode
import org.springframework.http.HttpStatus

enum class AuthErrorCode(
    override val status: HttpStatus,
    override val message: String,
) : ErrorCode {
    AUTH_MAGIC_LINK_INVALID(HttpStatus.UNAUTHORIZED, "Sign-in link is invalid or was already used."),
    AUTH_MAGIC_LINK_EXPIRED(HttpStatus.UNAUTHORIZED, "Sign-in link has expired."),
    AUTH_MAGIC_LINK_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "Wait before asking for another sign-in link."),
    AUTH_MAGIC_LINK_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in links for this address today."),
    AUTH_SIGN_UP_CONSENT_REQUIRED(
        HttpStatus.FORBIDDEN,
        "Signing up needs the age confirmation and the required consents.",
    ),
    AUTH_EMAIL_SEND_FAILED(HttpStatus.BAD_GATEWAY, "The sign-in email could not be sent."),
    ;

    override val code: String get() = name
}
