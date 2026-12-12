package app.gettruffle.domain.admin.exception

import app.gettruffle.global.error.ErrorCode
import org.springframework.http.HttpStatus

enum class AdminErrorCode(
    override val status: HttpStatus,
    override val message: String,
) : ErrorCode {
    INGESTION_ALREADY_RUNNING(HttpStatus.CONFLICT, "Ingestion for this source is already running."),
    INGESTION_SOURCE_UNAVAILABLE(HttpStatus.CONFLICT, "This source is disabled or has no API key."),
    ;

    override val code: String get() = name
}
