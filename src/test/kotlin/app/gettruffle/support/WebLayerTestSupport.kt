package app.gettruffle.support

import app.gettruffle.global.config.AdminProperties
import app.gettruffle.global.config.WebProperties
import app.gettruffle.global.error.BusinessException
import app.gettruffle.global.error.ErrorAlerts
import app.gettruffle.global.error.ErrorCode
import app.gettruffle.global.error.GlobalExceptionHandler
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.global.ratelimit.AuthRateLimiter
import app.gettruffle.global.security.ProblemDetailSecurityHandler
import app.gettruffle.global.security.SecurityConfig
import app.gettruffle.global.security.SessionAuthenticator
import app.gettruffle.global.security.SessionCookies
import jakarta.validation.Valid
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import org.apache.catalina.connector.ClientAbortException
import org.hibernate.exception.ConstraintViolationException
import org.hibernate.exception.ConstraintViolationException.ConstraintKind
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.security.authentication.TestingAuthenticationToken
import org.springframework.security.web.csrf.CsrfToken
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.io.IOException
import java.sql.SQLException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

val FIXED_INSTANT: Instant = Instant.parse("2026-01-01T00:00:00Z")

const val USER_TOKEN = "ts_probe-user-token"
const val ADMIN_TOKEN = "ts_probe-admin-token"

@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebProperties::class)
@Import(
    GlobalExceptionHandler::class,
    SecurityConfig::class,
    ProblemDetailSecurityHandler::class,
    SessionCookies::class,
)
class WebLayerTestConfig {
    @Bean
    fun clock(): Clock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC)

    @Bean
    fun errorAlerts(clock: Clock) = ErrorAlerts(AdminMail(FakeMailer(), AdminProperties()), clock)

    @Bean
    fun authRateLimiter(
        web: WebProperties,
        clock: Clock,
    ) = AuthRateLimiter(web, clock)

    @Bean
    fun probeAuthenticator() =
        SessionAuthenticator { token ->
            when (token) {
                USER_TOKEN -> {
                    TestingAuthenticationToken("user", null, "ROLE_${SecurityConfig.USER_ROLE}")
                }

                ADMIN_TOKEN -> {
                    TestingAuthenticationToken(
                        "admin",
                        null,
                        "ROLE_${SecurityConfig.USER_ROLE}",
                        "ROLE_${SecurityConfig.ADMIN_ROLE}",
                    )
                }

                else -> {
                    null
                }
            }
        }
}

enum class ProbeErrorCode(
    override val status: HttpStatus,
    override val message: String,
) : ErrorCode {
    PROBE_NOT_FOUND(HttpStatus.NOT_FOUND, "Probe was not found."),
    ;

    override val code: String get() = name
}

data class ProbeRequest(
    @field:NotBlank val title: String,
)

@RestController
@RequestMapping("/api/v1/probe")
class ProbeController {
    @GetMapping
    fun probe(): String = "probe"

    // Reading the token makes the CSRF filter write its cookie, as GET /auth/csrf does.
    @GetMapping("/csrf")
    fun csrf(token: CsrfToken): String = token.token.let { "csrf" }

    @PostMapping
    fun create(
        @Valid @RequestBody request: ProbeRequest,
    ): String = request.title

    @GetMapping("/business")
    fun business(): Nothing = throw BusinessException(ProbeErrorCode.PROBE_NOT_FOUND)

    @GetMapping("/boom")
    fun boom(): Nothing = throw IllegalStateException("secret internal detail")

    @GetMapping("/constraint")
    fun constraint(
        @RequestParam kind: ConstraintKind,
    ): Nothing =
        throw DataIntegrityViolationException(
            "violated",
            ConstraintViolationException("violated", SQLException("violated"), kind, "probe_constraint"),
        )

    @GetMapping("/abort")
    fun abort(): Nothing = throw ClientAbortException(IOException("Broken pipe"))

    @GetMapping("/page")
    fun page(
        @RequestParam @Min(1) page: Int,
    ): Int = page
}
