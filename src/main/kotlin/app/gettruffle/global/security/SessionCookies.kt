package app.gettruffle.global.security

import app.gettruffle.global.config.WebProperties
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseCookie
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant

@Component
class SessionCookies(
    private val web: WebProperties,
    private val clock: Clock,
) {
    fun read(request: HttpServletRequest): String? =
        request.cookies
            ?.firstOrNull { it.name == NAME }
            ?.value
            ?.takeIf { it.isNotEmpty() && it.length <= MAX_TOKEN_LENGTH }

    fun issue(
        token: String,
        expiresAt: Instant,
    ): ResponseCookie = build(token, Duration.between(clock.instant(), expiresAt).coerceAtLeast(Duration.ZERO))

    fun expired(): ResponseCookie = build("", Duration.ZERO)

    private fun build(
        value: String,
        maxAge: Duration,
    ): ResponseCookie =
        ResponseCookie
            .from(NAME, value)
            .httpOnly(true)
            .secure(web.cookieSecure)
            .sameSite("Lax")
            .path("/")
            .maxAge(maxAge)
            .build()

    companion object {
        const val NAME = "truffle_session"
        private const val MAX_TOKEN_LENGTH = 128
    }
}
