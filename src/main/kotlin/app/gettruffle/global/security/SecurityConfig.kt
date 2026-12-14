package app.gettruffle.global.security

import app.gettruffle.global.config.WebProperties
import app.gettruffle.global.ratelimit.AuthRateLimiter
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpMethod
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter
import org.springframework.security.web.csrf.CookieCsrfTokenRepository
import org.springframework.security.web.csrf.CsrfFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource
import java.time.Duration

@Configuration(proxyBeanMethods = false)
class SecurityConfig(
    private val problemDetailSecurityHandler: ProblemDetailSecurityHandler,
    private val sessionCookies: SessionCookies,
    private val authenticators: ObjectProvider<SessionAuthenticator>,
    private val web: WebProperties,
    private val authRateLimiter: AuthRateLimiter,
) {
    @Bean
    fun securityFilterChain(http: HttpSecurity): SecurityFilterChain =
        http
            // Mail clients send one-click unsubscribe (RFC 8058) without a CSRF token; the signed token protects it.
            .csrf { it.spa().csrfTokenRepository(csrfTokens()).ignoringRequestMatchers(UNSUBSCRIBE) }
            .cors { it.configurationSource(corsConfigurationSource()) }
            .httpBasic { it.disable() }
            .formLogin { it.disable() }
            .logout { it.disable() }
            .requestCache { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            // After CORS, so a refused browser request still carries the headers that let the page read the 429.
            .addFilterBefore(AuthRateLimitFilter(authRateLimiter, problemDetailSecurityHandler), CsrfFilter::class.java)
            .addFilterBefore(
                SessionCookieFilter(sessionCookies, authenticators.orderedStream().toList()),
                AnonymousAuthenticationFilter::class.java,
            ).exceptionHandling {
                it.authenticationEntryPoint(problemDetailSecurityHandler)
                it.accessDeniedHandler(problemDetailSecurityHandler)
            }.authorizeHttpRequests {
                it.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
                it.requestMatchers(HttpMethod.POST, *SIGN_IN_FLOWS, UNSUBSCRIBE).permitAll()
                it.requestMatchers(HttpMethod.GET, *PUBLIC_READS).permitAll()
                it.requestMatchers("/v3/api-docs", "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                it.requestMatchers("/error").permitAll()
                it.requestMatchers(*SIGN_IN_FLOWS, UNSUBSCRIBE).denyAll()
                it.requestMatchers("$API/admin/**").hasRole(ADMIN_ROLE)
                it.requestMatchers("$API/**").hasRole(USER_ROLE)
                it.anyRequest().denyAll()
            }.build()

    // The SPA default, with Secure from settings rather than from the request (a proxy may end TLS) and, when the web app
    // sits on a sibling host, the parent domain so its script can read the token.
    private fun csrfTokens(): CookieCsrfTokenRepository =
        CookieCsrfTokenRepository.withHttpOnlyFalse().apply {
            setCookieCustomizer { cookie ->
                cookie.secure(web.cookieSecure).sameSite("Lax")
                web.csrfCookieDomain?.let { cookie.domain(it) }
            }
        }

    private fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration =
            CorsConfiguration().apply {
                allowedOrigins = web.origins
                allowedMethods = listOf("GET", "POST", "PUT", "PATCH", "DELETE")
                allowedHeaders = listOf(HttpHeaders.CONTENT_TYPE, CSRF_HEADER)
                allowCredentials = true
                setMaxAge(Duration.ofHours(1))
            }
        return UrlBasedCorsConfigurationSource().apply { registerCorsConfiguration("/**", configuration) }
    }

    companion object {
        const val USER_ROLE = "USER"
        const val ADMIN_ROLE = "ADMIN"
        const val CSRF_HEADER = "X-XSRF-TOKEN"
        private const val API = "/api/v1"
        private const val UNSUBSCRIBE = "$API/mail/unsubscribe"
        private val SIGN_IN_FLOWS = arrayOf("$API/auth/magic-links", "$API/auth/sign-in")
        private val PUBLIC_READS =
            arrayOf(
                "$API/auth/csrf",
                "$API/announcements",
                "$API/announcements/**",
                "$API/mail/opens/*",
                "$API/mail/clicks/*",
            )
    }
}
