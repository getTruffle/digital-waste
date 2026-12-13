package app.gettruffle.global.error

import app.gettruffle.global.mail.AdminMail
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

// Mails operators about unhandled exceptions, at most once an hour per exception type (ops_alert takes over in M5).
@Component
class ErrorAlerts(
    private val adminMail: AdminMail,
    private val clock: Clock,
) {
    private val lastSent = ConcurrentHashMap<String, Instant>()

    fun report(
        where: String,
        ex: Throwable,
    ) {
        val now = clock.instant()
        val key = ex.javaClass.name
        // Claimed inside the atomic compute: comparing times afterwards lets two calls at the same instant both send.
        var claimed = false
        lastSent.compute(key) { _, previous ->
            if (isDue(previous, now)) {
                claimed = true
                now
            } else {
                previous
            }
        }
        if (!claimed) return
        adminMail.send(
            "처리하지 못한 예외: ${ex.javaClass.simpleName}",
            """
            구분: $where
            예외: $key
            위치: ${location(ex)}
            시각: $now
            같은 종류의 예외는 ${THROTTLE.toMinutes()}분 동안 다시 알리지 않습니다.
            """.trimIndent(),
        )
    }

    private fun isDue(
        previous: Instant?,
        now: Instant,
    ) = previous == null || previous.plus(THROTTLE) <= now

    // Only the first frame in our code: messages and full stacks can carry request data.
    private fun location(ex: Throwable): String =
        ex.stackTrace
            .firstOrNull { it.className.startsWith(ROOT_PACKAGE) }
            ?.let { "${it.className}.${it.methodName}:${it.lineNumber}" } ?: "unknown"

    private companion object {
        val THROTTLE: Duration = Duration.ofHours(1)
        const val ROOT_PACKAGE = "app.gettruffle."
    }
}
