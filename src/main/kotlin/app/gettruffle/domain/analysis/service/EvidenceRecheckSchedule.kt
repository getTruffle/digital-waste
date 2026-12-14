package app.gettruffle.domain.analysis.service

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

// With the worker: after a deploy that tightened the evidence check, stored analyses catch up within minutes, and later
// runs find nothing to do.
@Service
@ConditionalOnProperty(name = ["app.analysis.worker.enabled"], havingValue = "true")
class EvidenceRecheckSchedule(
    private val recheck: EvidenceRecheck,
) {
    @Scheduled(fixedDelayString = "PT30M", initialDelayString = "PT2M")
    fun run() {
        recheck.run()
    }
}
