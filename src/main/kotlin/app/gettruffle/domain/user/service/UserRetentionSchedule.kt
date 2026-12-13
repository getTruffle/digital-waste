package app.gettruffle.domain.user.service

import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Service

@Service
class UserRetentionSchedule(
    private val retention: UserRetention,
) {
    @Scheduled(cron = "0 0 4 * * *", zone = "Asia/Seoul")
    fun purge() {
        retention.purge()
    }
}
