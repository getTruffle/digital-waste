package app.gettruffle.domain.auth.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app.auth")
data class AuthProperties(
    val session: SessionPolicy,
    val magicLink: MagicLinkPolicy,
    val consentVersions: ConsentVersions,
) {
    data class SessionPolicy(
        val idleTimeout: Duration,
        val absoluteTimeout: Duration,
    ) {
        init {
            require(idleTimeout.isPositive) { "app.auth.session.idle-timeout must be positive" }
            require(idleTimeout <= absoluteTimeout) { "app.auth.session.idle-timeout must not exceed absolute-timeout" }
        }
    }

    data class MagicLinkPolicy(
        val ttl: Duration,
        val resendAfter: Duration,
        val dailyLimit: Int,
        // Local only: writes each link to the log and keeps it when the mail fails, for when no mail server runs.
        val logLinks: Boolean = false,
    ) {
        init {
            require(ttl.isPositive && !resendAfter.isNegative) { "app.auth.magic-link timings must be positive" }
            require(dailyLimit > 0) { "app.auth.magic-link.daily-limit must be positive" }
        }
    }

    // The document versions a new member agrees to, stored with each consent.
    data class ConsentVersions(
        val age14Plus: String,
        val terms: String,
        val privacy: String,
        val notificationMail: String,
    ) {
        val all: List<String> get() = listOf(age14Plus, terms, privacy, notificationMail)

        init {
            require(all.all { it.isNotBlank() && it.length <= MAX_VERSION_LENGTH }) {
                "app.auth.consent-versions must be 1 to $MAX_VERSION_LENGTH characters"
            }
        }
    }

    private companion object {
        const val MAX_VERSION_LENGTH = 20
    }
}
