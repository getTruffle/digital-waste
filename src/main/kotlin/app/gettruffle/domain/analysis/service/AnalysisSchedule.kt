package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalysisRun
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
@ConditionalOnProperty(name = ["app.analysis.worker.enabled"], havingValue = "true")
class AnalysisSchedule(
    private val worker: AnalysisWorker,
    private val properties: AnalysisProperties,
    private val clock: Clock,
) {
    // A full run where every call succeeded means more work is waiting, so the next run starts at once instead of 30
    // seconds later. Any failure ends the burst: during an outage the queue must not burn its attempts in minutes.
    @Scheduled(fixedDelayString = "PT30S", initialDelayString = "PT1M")
    fun run() {
        val until = clock.instant().plus(BURST)
        do {
            val run = worker.runOnce()
        } while (run.cleanAndFull() && clock.instant().isBefore(until))
    }

    private fun AnalysisRun.cleanAndFull() = !limited && succeeded == properties.concurrency

    private companion object {
        val BURST: Duration = Duration.ofMinutes(5)
    }
}
