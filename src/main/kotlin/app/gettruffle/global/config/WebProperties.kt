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
) {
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
    }

    private fun isOrigin(value: String): Boolean {
        val uri = URI.create(value)
        return uri.scheme in setOf("http", "https") && uri.host != null && uri.path.isNullOrEmpty()
    }
}
