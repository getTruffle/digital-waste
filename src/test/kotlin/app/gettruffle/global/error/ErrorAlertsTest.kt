package app.gettruffle.global.error

import app.gettruffle.global.config.AdminProperties
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.support.FakeMailer
import app.gettruffle.support.MutableClock
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ErrorAlertsTest {
    private val mailer = FakeMailer()
    private val clock = MutableClock(Instant.parse("2026-12-14T00:00:00Z"))
    private val alerts = ErrorAlerts(AdminMail(mailer, AdminProperties(listOf("ops@gettruffle.app"))), clock)

    @Test
    fun `처리 못 한 예외를 종류와 위치만 담아 관리자에게 보낸다`() {
        alerts.report("HTTP 500", IllegalStateException("token=ts_secret user@example.com"))

        val mail = mailer.sentTo("ops@gettruffle.app").single()
        assertEquals("[Truffle 운영] 처리하지 못한 예외: IllegalStateException", mail.subject)
        assertTrue(mail.text.contains("구분: HTTP 500"))
        assertTrue(mail.text.contains("예외: java.lang.IllegalStateException"))
        assertTrue(mail.text.contains("위치: app.gettruffle.global.error.ErrorAlertsTest."))
        assertFalse(mail.text.contains("ts_secret"))
        assertFalse(mail.text.contains("user@example.com"))
    }

    @Test
    fun `같은 종류는 한 시간 안에 다시 보내지 않고 다른 종류는 보낸다`() {
        alerts.report("HTTP 500", IllegalStateException())
        clock.advance(Duration.ofMinutes(59))
        alerts.report("HTTP 500", IllegalStateException())
        alerts.report("스케줄 잡", IllegalArgumentException())
        clock.advance(Duration.ofMinutes(1))
        alerts.report("HTTP 500", IllegalStateException())

        val subjects = mailer.all().map { it.subject.substringAfter(": ") }
        assertEquals(listOf("IllegalStateException", "IllegalArgumentException", "IllegalStateException"), subjects)
    }

    @Test
    fun `같은 시각에 같은 종류가 두 번 와도 한 번만 보낸다`() {
        alerts.report("스케줄 잡", IllegalStateException())
        alerts.report("스케줄 잡", IllegalStateException())

        assertEquals(1, mailer.all().size)
    }

    @Test
    fun `여러 스레드가 동시에 같은 종류를 알려도 한 번만 보낸다`() {
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(THREADS)
        try {
            val calls =
                (1..THREADS).map {
                    pool.submit { start.await().also { alerts.report("HTTP 500", IllegalStateException()) } }
                }
            start.countDown()
            calls.forEach { it.get(5, TimeUnit.SECONDS) }
        } finally {
            pool.shutdownNow()
        }

        assertEquals(1, mailer.all().size)
    }

    @Test
    fun `받는 사람이 없으면 보내지 않는다`() {
        val silent = ErrorAlerts(AdminMail(mailer, AdminProperties()), clock)

        silent.report("HTTP 500", IllegalStateException())

        assertTrue(mailer.all().isEmpty())
    }

    private companion object {
        const val THREADS = 16
    }
}
