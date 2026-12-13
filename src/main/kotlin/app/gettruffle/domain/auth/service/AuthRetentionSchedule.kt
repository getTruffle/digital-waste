package app.gettruffle.domain.auth.service

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
class AuthRetentionSchedule(
    private val retention: AuthRetention,
) {
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    fun purge() {
        retention.purge()
    }
}
