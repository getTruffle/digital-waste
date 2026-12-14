package app.gettruffle.domain.analysis.service

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

// Runs even when the worker is switched off: retention is a promise about stored data, not about analysing.
@Service
class AnalysisRetentionSchedule(
    private val retention: AnalysisRetention,
) {
    @Scheduled(cron = "0 10 4 * * *", zone = "Asia/Seoul")
    fun purge() {
        retention.purge()
    }
}
