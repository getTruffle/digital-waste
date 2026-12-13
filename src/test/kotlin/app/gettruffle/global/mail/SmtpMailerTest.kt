package app.gettruffle.global.mail

import app.gettruffle.global.config.AppMailProperties
import jakarta.mail.internet.InternetAddress
import org.junit.jupiter.api.Test
import org.springframework.mail.MailPreparationException
import org.springframework.mail.javamail.JavaMailSenderImpl
import java.io.ByteArrayOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SmtpMailerTest {
    private val mailer = SmtpMailer(JavaMailSenderImpl(), AppMailProperties("Truffle <no-reply@gettruffle.app>"))

    @Test
    fun `HTML 메일은 텍스트 대체본과 헤더를 함께 담는다`() {
        val message =
            MailMessage(
                to = "user@example.com",
                subject = "이번 주 공고",
                text = "plain body",
                html = "<p>html body</p>",
                headers = mapOf("List-Unsubscribe" to UNSUBSCRIBE),
            )

        val mime = mailer.build(message).apply { saveChanges() }

        val raw = ByteArrayOutputStream().also { mime.writeTo(it) }.toString(Charsets.UTF_8)
        assertEquals("no-reply@gettruffle.app", (mime.from.single() as InternetAddress).address)
        assertEquals("user@example.com", (mime.allRecipients.single() as InternetAddress).address)
        assertEquals("이번 주 공고", mime.subject)
        assertEquals(UNSUBSCRIBE, mime.getHeader("List-Unsubscribe", null))
        assertTrue("text/plain" in raw && "text/html" in raw)
    }

    @Test
    fun `받을 수 없는 주소는 보내기 전에 메일 예외로 알린다`() {
        assertFailsWith<MailPreparationException> {
            mailer.build(MailMessage(to = "a,b@example.com", subject = "제목", text = "plain body"))
        }
    }

    @Test
    fun `HTML이 없으면 텍스트 한 부분으로 보낸다`() {
        val mime =
            mailer.build(MailMessage(to = "user@example.com", subject = "제목", text = "plain body")).apply {
                saveChanges()
            }

        assertTrue(mime.contentType.startsWith("text/plain"))
    }

    @Test
    fun `메일 메시지를 문자열로 바꿔도 수신자 주소가 드러나지 않는다`() {
        val message = MailMessage(to = "user@example.com", subject = "제목", text = "plain body")

        assertFalse("user@example.com" in message.toString())
    }

    private companion object {
        const val UNSUBSCRIBE = "<https://api.gettruffle.app/api/v1/mail/unsubscribe?token=signed>"
    }
}
