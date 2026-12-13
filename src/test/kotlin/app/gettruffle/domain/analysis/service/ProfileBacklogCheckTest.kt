package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProfileBacklogCheckTest : IntegrationTest() {
    @Autowired
    private lateinit var profiles: AnnouncementProfiles

    @Autowired
    private lateinit var properties: AnalysisProperties

    @Autowired
    private lateinit var adminMail: AdminMail

    @Autowired
    private lateinit var refresh: ProfileRefresh

    @Test
    fun `서식본 없이 30분이 지난 공고가 있으면 알리고 6시간마다만 다시 알리며 해소되면 복구를 한 번 알린다`() {
        // A fresh instance: the alert state lives in memory and must not leak between tests.
        val check = ProfileBacklogCheck(profiles, properties, adminMail, clock)
        val stale = createAnnouncement(firstSeenAt = clock.instant().minus(Duration.ofMinutes(31)))
        createAnnouncement(firstSeenAt = clock.instant().minus(Duration.ofMinutes(29)))

        val backlog = check.run()

        assertEquals(1, backlog.count)
        assertEquals(listOf(stale), backlog.sampleIds)
        val alert = alerts().single()
        assertEquals("[Truffle 운영] 공통 서식본 지연: 1건", alert.subject)
        assertTrue(stale.toString() in alert.text)

        clock.advance(Duration.ofHours(6).minusMinutes(1))
        check.run()
        assertEquals(1, alerts().size)

        clock.advance(Duration.ofMinutes(1))
        check.run()
        assertEquals(2, alerts().size)

        refresh.runOnce()
        assertEquals(0, check.run().count)
        assertEquals("[Truffle 운영] 공통 서식본 복구", alerts().last().subject)
        check.run()
        assertEquals(3, alerts().size)
    }

    @Test
    fun `밀린 공고가 없으면 알리지 않는다`() {
        val check = ProfileBacklogCheck(profiles, properties, adminMail, clock)
        createAnnouncement(firstSeenAt = clock.instant().minus(Duration.ofHours(2)))
        refresh.runOnce()

        val backlog = check.run()

        assertEquals(0, backlog.count)
        assertNull(backlog.oldestChangedAt)
        assertEquals(0, alerts().size)
    }

    private fun alerts() = mailer.sentTo("ops@gettruffle.app")
}
