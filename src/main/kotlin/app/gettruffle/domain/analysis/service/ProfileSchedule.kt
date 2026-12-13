package app.gettruffle.domain.analysis.service

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

// Ingestion cannot call analysis, so new and changed announcements are picked up a few minutes after each run.
@Service
@ConditionalOnProperty(name = ["app.analysis.profile.enabled"], havingValue = "true")
class ProfileSchedule(
    private val refresh: ProfileRefresh,
    private val backlogCheck: ProfileBacklogCheck,
) {
    @Scheduled(fixedDelayString = "PT5M", initialDelayString = "PT1M")
    fun run() = refresh.runOnce()

    // Starts after the first refresh has had time to rebuild everything a version bump invalidated.
    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT30M")
    fun checkBacklog() = backlogCheck.run()
}
