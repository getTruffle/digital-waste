package app.gettruffle.domain.auth.config

import org.springframework.core.env.Environment
import org.springframework.core.env.Profiles
import org.springframework.stereotype.Component

// Fails startup when a local-only setting would reach a real server: links in the log next to a real mail server
// (including a deploy that forgot its profile and fell back to local), or placeholder consent documents.
@Component
class AuthSettingsCheck(
    properties: AuthProperties,
    environment: Environment,
) {
    init {
        val mailHost = environment.getProperty("spring.mail.host", "localhost")
        val developerRun = environment.acceptsProfiles(Profiles.of("local", "test"))
        require(!properties.magicLink.logLinks || (developerRun && (mailHost.isBlank() || mailHost in LOOPBACK))) {
            "app.auth.magic-link.log-links is only for local runs against a local mail server"
        }
        val versions = properties.consentVersions
        require(
            developerRun || listOf(versions.age14Plus, versions.terms, versions.privacy).none { it.startsWith(DRAFT) },
        ) {
            "app.auth.consent-versions must name published documents outside local and test"
        }
    }

    private companion object {
        val LOOPBACK = setOf("localhost", "127.0.0.1", "::1")
        const val DRAFT = "draft-"
    }
}
