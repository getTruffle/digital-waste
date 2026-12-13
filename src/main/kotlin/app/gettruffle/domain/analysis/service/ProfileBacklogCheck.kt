package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.announcement.dto.ProfileBacklog
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.global.mail.AdminMail
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

// Filtered public lists leave out announcements without a current copy, so operators hear when copies fall behind:
// once when it starts, again only after the renotify interval, and once when it clears. OpsAlerts takes this over (M5).
@Service
class ProfileBacklogCheck(
    private val profiles: AnnouncementProfiles,
    private val properties: AnalysisProperties,
    private val adminMail: AdminMail,
    private val clock: Clock,
) {
    private var alertedAt: Instant? = null

    @Synchronized
    fun run(): ProfileBacklog {
        val now = clock.instant()
        val settings = properties.profile
        val backlog = profiles.backlog(SourceProfiles.VERSION, now.minus(settings.staleAfter), SAMPLE)
        val last = alertedAt
        if (backlog.count == 0L) {
            if (last != null) {
                adminMail.send("공통 서식본 복구", recovered(now))
                alertedAt = null
            }
        } else if (last == null || !last.plus(settings.renotifyAfter).isAfter(now)) {
            adminMail.send("공통 서식본 지연: ${backlog.count}건", behind(backlog, now))
            alertedAt = now
        }
        return backlog
    }

    private fun behind(
        backlog: ProfileBacklog,
        now: Instant,
    ) = """
        단계: 공통 서식본
        결과: 지연
        현재 서식본이 없는 공고: ${backlog.count}건 (내용이 바뀐 지 ${properties.profile.staleAfter.toMinutes()}분 넘음)
        가장 오래된 변경 시각: ${backlog.oldestChangedAt}
        예: ${backlog.sampleIds.joinToString()}
        매핑 버전: ${SourceProfiles.VERSION}
        영향: 필터를 준 공개 목록에서 이 공고들이 빠진다
        확인: 로그 "Profiles not built", 처리하지 못한 예외 메일, app.analysis.profile.enabled
        시각: $now
        같은 문제는 ${properties.profile.renotifyAfter.toHours()}시간마다만 다시 알립니다.
        """.trimIndent()

    private fun recovered(now: Instant) =
        """
        단계: 공통 서식본
        결과: 복구 (지연된 공고 없음)
        시각: $now
        """.trimIndent()

    private companion object {
        const val SAMPLE = 10
    }
}
