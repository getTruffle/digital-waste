package app.gettruffle.global.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.filter.OncePerRequestFilter

// Not a bean on purpose: Spring Boot would also register it as a servlet filter.
class SessionCookieFilter(
    private val cookies: SessionCookies,
    private val authenticators: List<SessionAuthenticator>,
) : OncePerRequestFilter() {
    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = cookies.read(request)
        if (token != null && SecurityContextHolder.getContext().authentication == null) {
            authenticators.firstNotNullOfOrNull { it.authenticate(token) }?.let { authentication ->
                SecurityContextHolder.getContext().authentication = authentication
            }
        }
        filterChain.doFilter(request, response)
    }
}
