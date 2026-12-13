package app.gettruffle.global.mail

import app.gettruffle.global.config.AppMailProperties
import jakarta.mail.MessagingException
import jakarta.mail.internet.MimeMessage
import org.springframework.mail.MailPreparationException
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.stereotype.Component

@Component
class SmtpMailer(
    private val sender: JavaMailSender,
    private val properties: AppMailProperties,
) : Mailer {
    override fun send(message: MailMessage) = sender.send(build(message))

    // A rejected address fails while building, before any send; callers handle both as MailException.
    fun build(message: MailMessage): MimeMessage =
        try {
            val mime = sender.createMimeMessage()
            MimeMessageHelper(mime, message.html != null, Charsets.UTF_8.name()).apply {
                setFrom(properties.from)
                setTo(message.to)
                setSubject(message.subject)
                if (message.html == null) setText(message.text) else setText(message.text, message.html)
            }
            message.headers.forEach(mime::setHeader)
            mime
        } catch (failure: MessagingException) {
            throw MailPreparationException("Could not build the mail message", failure)
        }
}
