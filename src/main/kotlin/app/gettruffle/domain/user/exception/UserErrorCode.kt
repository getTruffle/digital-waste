package app.gettruffle.domain.user.exception

import app.gettruffle.global.error.ErrorCode
import org.springframework.http.HttpStatus

enum class UserErrorCode(
    override val status: HttpStatus,
    override val message: String,
) : ErrorCode {
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "User was not found."),
    USER_EMAIL_INVALID(HttpStatus.BAD_REQUEST, "Email address is invalid."),
    ;

    override val code: String get() = name
}
