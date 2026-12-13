package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.ProfileRun
import app.gettruffle.domain.announcement.dto.ProfileCursor
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.global.error.ErrorAlerts
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.util.UUID

// Builds the common-format copy for announcements that lack one or changed since; each copy commits on its own. The
// cursor moves past copies that fail, so one broken announcement never holds back the ones after it; failures are
// retried on the next run.
@Service
class ProfileRefresh(
    private val profiles: AnnouncementProfiles,
    private val properties: AnalysisProperties,
    private val builder: ProfileBuilder,
    private val errorAlerts: ErrorAlerts,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun runOnce(): ProfileRun {
        val batchSize = properties.profile.batchSize
        var cursor = ProfileCursor.START
        var built = 0
        val failures = mutableListOf<Pair<UUID, RuntimeException>>()
        for (round in 1..properties.profile.maxBatches) {
            val batch = profiles.pending(SourceProfiles.VERSION, batchSize, cursor)
            batch.inputs.forEach { input ->
                try {
                    profiles.save(input, SourceProfiles.VERSION, builder.build(input))
                    built++
                } catch (e: RuntimeException) {
                    failures += input.id to e
                }
            }
            cursor = batch.next ?: break
            if (batch.inputs.size < batchSize) break
        }
        if (failures.isNotEmpty()) report(failures)
        return ProfileRun(built, failures.size)
    }

    private fun report(failures: List<Pair<UUID, RuntimeException>>) {
        val (_, first) = failures.first()
        log.warn(
            "Profiles not built: count={} sample={} error={}",
            failures.size,
            failures.take(SAMPLE).map { it.first },
            first.javaClass.simpleName,
        )
        errorAlerts.report("공통 서식본 생성 (${failures.size}건 실패)", first)
    }

    private companion object {
        const val SAMPLE = 10
    }
}
