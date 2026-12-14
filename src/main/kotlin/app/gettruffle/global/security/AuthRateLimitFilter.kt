package app.gettruffle.global.security

import app.gettruffle.global.error.CommonErrorCode
import app.gettruffle.global.ratelimit.AuthRateLimiter
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.web.filter.OncePerRequestFilter

// The address is the client's own only when the reverse proxy writes X-Forwarded-For (server.forward-headers-strategy).
class AuthRateLimitFilter(
    private val limiter: AuthRateLimiter,
    private val problems: ProblemDetailSecurityHandler,
) : OncePerRequestFilter() {
    // Matched on the decoded path like the routes, so a percent-encoded spelling of the same path is counted too.
    override fun shouldNotFilter(request: HttpServletRequest): Boolean = !SIGN_IN_FLOW.matches(request)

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
        val SIGN_IN_FLOW: PathPatternRequestMatcher =
            PathPatternRequestMatcher.pathPattern(
                HttpMethod.POST,
                "/api/v1/auth/**",
            )
    }
}
