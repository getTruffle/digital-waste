package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import tools.jackson.databind.json.JsonMapper

// Builds the common-format copy for announcements that lack one or changed since; each copy commits on its own.
@Service
class ProfileRefresh(
    private val profiles: AnnouncementProfiles,
    private val properties: AnalysisProperties,
    private val json: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun runOnce(): Int {
        var built = 0
        repeat(properties.profile.maxBatches) {
            val batch = profiles.pending(SourceProfiles.VERSION, properties.profile.batchSize)
            if (batch.isEmpty()) return built
            var progressed = 0
            batch.forEach { input ->
                try {
                    profiles.save(input, SourceProfiles.VERSION, SourceProfiles.build(input, json))
                    progressed++
                } catch (e: RuntimeException) {
                    log.warn("Profile not built: announcement={} error={}", input.id, e.javaClass.simpleName)
                }
            }
            built += progressed
            // A batch that only fails would come back unchanged, so stop instead of spinning.
            if (progressed == 0) return built
        }
        return built
    }
}
