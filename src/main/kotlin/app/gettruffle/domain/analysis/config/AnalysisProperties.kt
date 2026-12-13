package app.gettruffle.domain.analysis.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("app.analysis")
data class AnalysisProperties(
    val profile: Profile = Profile(),
    val worker: Worker = Worker(),
    val model: Model = Model(),
    val promptVersion: String = "v4",
    val maxInputChars: Int = 20_000,
    // Thinking models spend part of this on reasoning before the JSON, so it is far above the answer's own size.
    val maxOutputTokens: Int = 8_000,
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
        // A run calls its claims side by side, so the lease must outlast one call with all its retries and their waits,
        // or a claim could expire and be taken again while it is still being worked on.
        require(
            lease >
                model.anthropic.timeout
                    .plus(RETRY_WAIT)
                    .multipliedBy(model.anthropic.maxRetries + 1L),
        ) {
            "app.analysis.lease must exceed the model timeout plus the retry wait, times the attempts"
        }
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

    // The provider picks the LanguageModel bean: "stub" by default, "anthropic" for Claude (D1, 2026-12-14).
    data class Model(
        val provider: String = "stub",
        val anthropic: Anthropic = Anthropic(),
    ) {
        init {
            require(provider != ANTHROPIC || anthropic.apiKey.isNotBlank()) {
                "app.analysis.model.anthropic.api-key is required when the provider is anthropic"
            }
        }
    }

    // effort null keeps the model's own default; the golden set decides whether extraction needs more or less.
    data class Anthropic(
        val apiKey: String = "",
        val model: String = "claude-haiku-5-5",
        val effort: String? = null,
        val timeout: Duration = Duration.ofSeconds(90),
        // The worker retries with backoff and counts every call against the daily caps; SDK retries would not be counted.
        val maxRetries: Int = 0,
    ) {
        init {
            require(model.isNotBlank()) { "app.analysis.model.anthropic.model must not be blank" }
            require(
                effort == null || effort in EFFORTS,
            ) { "app.analysis.model.anthropic.effort must be one of $EFFORTS" }
            require(timeout.isPositive && maxRetries in 0..5) { "app.analysis.model.anthropic limits are out of range" }
        }

        // Keeps the key out of logs and startup failure messages.
        override fun toString() = "Anthropic(model=$model, effort=$effort, timeout=$timeout, maxRetries=$maxRetries)"
    }

    private companion object {
        // The client honours the API's retry-after between attempts; a minute covers one such wait.
        val RETRY_WAIT: Duration = Duration.ofMinutes(1)
        val PROMPT_VERSION = Regex("v\\d+")
        const val ANTHROPIC = "anthropic"
        val EFFORTS = setOf("low", "medium", "high", "xhigh", "max")
    }
}
