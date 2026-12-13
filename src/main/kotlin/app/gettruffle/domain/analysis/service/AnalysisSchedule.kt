package app.gettruffle.domain.analysis.service

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
@ConditionalOnProperty(name = ["app.analysis.worker.enabled"], havingValue = "true")
class AnalysisSchedule(
    private val worker: AnalysisWorker,
) {
    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT1M")
    fun run() = worker.runOnce()
}
