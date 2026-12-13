package app.gettruffle.domain.analysis.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app.analysis")
data class AnalysisProperties(
    val profile: Profile = Profile(),
) {
    // The common-format copy is rule-based and cheap, so a run can work through the whole backlog in batches.
    data class Profile(
        val enabled: Boolean = true,
        val batchSize: Int = 500,
        val maxBatches: Int = 40,
        val staleAfter: Duration = Duration.ofMinutes(30),
        val renotifyAfter: Duration = Duration.ofHours(6),
    ) {
        init {
            require(
                batchSize in 1..2000 && maxBatches in 1..1000,
            ) { "app.analysis.profile batch limits are out of range" }
            require(
                staleAfter.isPositive && renotifyAfter.isPositive,
            ) { "app.analysis.profile durations must be positive" }
        }
    }
}
