package app.gettruffle.global.security

import app.gettruffle.global.error.CommonErrorCode
import app.gettruffle.global.ratelimit.AuthRateLimiter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.web.filter.OncePerRequestFilter

// The address is the client's own only when the reverse proxy writes X-Forwarded-For (server.forward-headers-strategy).
class AuthRateLimitFilter(
    private val limiter: AuthRateLimiter,
    private val problems: ProblemDetailSecurityHandler,
) : OncePerRequestFilter() {
    override fun shouldNotFilter(request: HttpServletRequest): Boolean =
        request.method != HttpMethod.POST.name() || !request.requestURI.startsWith(PREFIX)

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        chain: FilterChain,
    ) {
        val wait = limiter.tryAcquire(request.remoteAddr)
        if (wait == null) return chain.doFilter(request, response)
        response.setHeader(HttpHeaders.RETRY_AFTER, wait.toString())
        problems.write(response, CommonErrorCode.TOO_MANY_REQUESTS)
    }

    private companion object {
        const val PREFIX = "/api/v1/auth/"
    }
}
