package app.gettruffle.domain.analysis.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app.analysis")
data class AnalysisProperties(
    val profile: Profile = Profile(),
    val worker: Worker = Worker(),
    val model: Model = Model(),
    val promptVersion: String = "v1",
    val maxInputChars: Int = 20_000,
    val maxOutputTokens: Int = 2_000,
    val concurrency: Int = 2,
    val lease: Duration = Duration.ofMinutes(5),
    val maxAttempts: Int = 3,
    val retryDelay: Duration = Duration.ofMinutes(1),
    val dailyCalls: Int = 500,
    val dailyTokens: Int = 2_000_000,
) {
    init {
        require(promptVersion.matches(PROMPT_VERSION)) { "app.analysis.prompt-version must look like v1" }
        require(
            maxInputChars > 0 && maxOutputTokens > 0 && concurrency in 1..20 && maxAttempts in 1..10,
        ) { "app.analysis limits are out of range" }
        require(dailyCalls > 0 && dailyTokens > 0) { "app.analysis daily caps must be positive" }
        require(lease.isPositive && retryDelay.isPositive) { "app.analysis durations must be positive" }
    }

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

    data class Worker(
        val enabled: Boolean = true,
    )

    // The provider picks the LanguageModel bean: "stub" locally until D1 settles the real one.
    data class Model(
        val provider: String = "stub",
    )

    private companion object {
        val PROMPT_VERSION = Regex("v\\d+")
    }
}
