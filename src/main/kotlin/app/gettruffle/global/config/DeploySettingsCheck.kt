package app.gettruffle.global.config

import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.stereotype.Component
import java.net.URI

// Fails startup when a server would run with settings meant for a developer machine: no profile at all, cookies without
// Secure, or a web app address on http or localhost that sign-in links and CORS would then point at.
@Component
class DeploySettingsCheck(
    web: WebProperties,
    environment: Environment,
) {
    init {
        require(environment.activeProfiles.isNotEmpty()) {
            "spring.profiles.active must be set: local or test on a developer machine, the server's profile elsewhere"
        }
        if (!environment.acceptsProfiles(Profiles.of("local", "test"))) {
            require(web.cookieSecure) { "app.web.cookie-secure must be true outside local and test" }
            (web.origins + web.clientUrl).forEach { address ->
                require(isPublicHttps(address)) {
                    "app.web.origins and app.web.client-url must be https on a public host outside local and test: $address"
                }
            }
        }
    }

    private fun isPublicHttps(address: String): Boolean {
        val uri = URI.create(address)
        return uri.scheme == "https" && uri.host !in LOOPBACK
    }

    private companion object {
        val LOOPBACK = setOf("localhost", "127.0.0.1", "[::1]", "::1")
    }
}
