package app.gettruffle.global.security

import app.gettruffle.global.error.CommonErrorCode
import app.gettruffle.global.error.ErrorCode
import app.gettruffle.global.error.ProblemDetails
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.access.AccessDeniedException
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.access.AccessDeniedHandler
import org.springframework.security.web.csrf.CsrfException
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

@Component
class ProblemDetailSecurityHandler(
    private val jsonMapper: JsonMapper,
    private val clock: Clock,
    private val cookies: SessionCookies,
) : AuthenticationEntryPoint,
    AccessDeniedHandler {
    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException,
    ) {
        // A cookie that did not authenticate is stale; drop it so the browser stops sending it.
        if (cookies.read(request) != null) response.addHeader(HttpHeaders.SET_COOKIE, cookies.expired().toString())
        write(response, CommonErrorCode.UNAUTHORIZED)
    }

    override fun handle(
        request: HttpServletRequest,
        response: HttpServletResponse,
        accessDeniedException: AccessDeniedException,
    ) = write(
        response,
        if (accessDeniedException is CsrfException) CommonErrorCode.CSRF_TOKEN_INVALID else CommonErrorCode.FORBIDDEN,
    )

    fun write(
        response: HttpServletResponse,
        errorCode: ErrorCode,
    ) {
        response.status = errorCode.status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        response.characterEncoding = Charsets.UTF_8.name()
        jsonMapper.writeValue(response.outputStream, ProblemDetails.of(errorCode, clock))
    }
}
