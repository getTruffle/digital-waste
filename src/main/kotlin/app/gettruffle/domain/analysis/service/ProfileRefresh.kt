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
        val failures = Failures()
        for (round in 1..properties.profile.maxBatches) {
            val batch = profiles.pending(SourceProfiles.VERSION, batchSize, cursor)
            batch.inputs.forEach { input ->
                try {
                    profiles.save(input, SourceProfiles.VERSION, builder.build(input))
                    built++
                } catch (e: RuntimeException) {
                    failures.add(input.id, e)
                }
            }
            cursor = batch.next ?: break
            if (batch.inputs.size < batchSize) break
        }
        failures.first?.let { report(failures, it) }
        return ProfileRun(built, failures.count)
    }

    private fun report(
        failures: Failures,
        first: RuntimeException,
    ) {
        log.warn("Profiles not built: count={} sample={} errors={}", failures.count, failures.sample, failures.byType)
        errorAlerts.report("공통 서식본 생성 (${failures.count}건 실패)", first)
    }

    // Keeps one exception for the alert and only a sample of ids, however many copies fail in a run.
    private class Failures {
        var first: RuntimeException? = null
            private set
        var count = 0
            private set
        val sample = mutableListOf<UUID>()
        val byType = sortedMapOf<String, Int>()

        fun add(
            id: UUID,
            e: RuntimeException,
        ) {
            if (first == null) first = e
            count++
            if (sample.size < SAMPLE) sample += id
            byType.merge(e.javaClass.simpleName, 1, Int::plus)
        }
    }

    private companion object {
        const val SAMPLE = 10
    }
}
