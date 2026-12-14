package app.gettruffle.domain.ingestion.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.DayOfWeek
import java.time.Duration

@ConfigurationProperties("app.ingestion")
data class IngestionProperties(
    val enabled: Boolean,
    // Off by default; set it for a first run so collection does not wait for the 05:00 schedule.
    val runOnStartup: Boolean = false,
    val connectTimeout: Duration = Duration.ofSeconds(3),
    val readTimeout: Duration = Duration.ofSeconds(30),
    val maxRetries: Long = 3,
    val retryDelay: Duration = Duration.ofSeconds(1),
    val dropThreshold: Double = 0.5,
    val sources: Sources,
) {
    data class Sources(
        val kStartup: SourceSettings,
        val bizinfo: SourceSettings,
        val scholarship: SourceSettings,
        val gov24: SourceSettings,
        val bizinfoEvent: SourceSettings,
        val socialEnterprise: SourceSettings,
        val subsidy: SourceSettings,
        val youthCenter: SourceSettings,
    )

    data class SourceSettings(
        val enabled: Boolean,
        val baseUrl: String,
        val apiKey: String,
        val pageSize: Int = 500,
        val maxPages: Int = 20,
        val runOn: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    ) {
        // A source without a key is skipped instead of failing every run.
        val configured: Boolean get() = enabled && apiKey.isNotBlank()

        init {
            require(baseUrl.startsWith("https://")) { "app.ingestion.sources.*.base-url must use https" }
            require(pageSize in 1..1000 && maxPages > 0) { "app.ingestion.sources.* paging limits are out of range" }
            require(runOn.isNotEmpty()) { "app.ingestion.sources.*.run-on needs at least one day" }
        }

        override fun toString() =
            "SourceSettings(enabled=$enabled, baseUrl=$baseUrl, pageSize=$pageSize, maxPages=$maxPages)"
    }

    init {
        require(
            connectTimeout > Duration.ZERO && readTimeout > Duration.ZERO,
        ) { "app.ingestion timeouts must be positive" }
        require(maxRetries in 0..5 && !retryDelay.isNegative) { "app.ingestion retry settings are out of range" }
        require(dropThreshold > 0 && dropThreshold < 1) { "app.ingestion.drop-threshold must be between 0 and 1" }
    }
}
