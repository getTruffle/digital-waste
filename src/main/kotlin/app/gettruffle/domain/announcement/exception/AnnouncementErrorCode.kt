package app.gettruffle.domain.announcement.exception

import app.gettruffle.global.error.ErrorCode
import org.springframework.http.HttpStatus

enum class AnnouncementErrorCode(
    override val status: HttpStatus,
    override val message: String,
) : ErrorCode {
    ANNOUNCEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "Announcement was not found."),
    ;

    override val code: String get() = name
}
