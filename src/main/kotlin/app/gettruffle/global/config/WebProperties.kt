package app.gettruffle.global.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.net.URI
import java.time.Duration

@ConfigurationProperties("app.web")
data class WebProperties(
    val origins: List<String>,
    // The web app's address; sign-in links in mail point at its callback page.
    val clientUrl: String,
    val cookieSecure: Boolean,
    val authRateLimit: RateLimit = RateLimit(),
    // Parent domain for the CSRF cookie when the web app and the API sit on sibling hosts (gettruffle.app and
    // api.gettruffle.app): the web app's script must read the token. Unset or blank keeps it on the API host (local).
    val csrfCookieDomain: String? = null,
) {
    // A blank value (an unset variable passed through compose as "") means no domain, not an invalid one.
    val cookieDomain: String? get() = csrfCookieDomain?.trim()?.ifEmpty { null }

    data class RateLimit(
        val maxRequests: Int = 20,
        val window: Duration = Duration.ofMinutes(10),
    ) {
        init {
            require(maxRequests > 0 && window.isPositive) { "app.web.auth-rate-limit must be positive" }
        }
    }

    init {
        require(origins.isNotEmpty()) { "app.web.origins must not be empty" }
        origins.forEach { origin ->
            require(isOrigin(origin)) { "app.web.origins must be scheme://host[:port] without a path: $origin" }
        }
        require(isOrigin(clientUrl)) { "app.web.client-url must be scheme://host[:port] without a path: $clientUrl" }
        cookieDomain?.let { domain ->
            require(
                DOMAIN.matches(domain),
            ) { "app.web.csrf-cookie-domain must be a bare domain such as gettruffle.app" }
            val host = URI.create(clientUrl).host
            require(host == domain || host.endsWith(".$domain")) {
                "app.web.csrf-cookie-domain must cover the client-url host, or the web app cannot read the token"
            }
        }
    }

    private companion object {
        val DOMAIN = Regex("^(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\\.)+[a-z]{2,}$")
    }

    private fun isOrigin(value: String): Boolean {
        val uri = URI.create(value)
        return uri.scheme in setOf("http", "https") && uri.host != null && uri.path.isNullOrEmpty()
    }
}
