package app.gettruffle.global.mail

import app.gettruffle.global.config.AdminProperties
import org.slf4j.LoggerFactory
import org.springframework.mail.MailException
import org.springframework.stereotype.Component

// Operator alerts until OpsAlerts takes over (M5). Bodies never carry personal or request data, only public ids.
@Component
class AdminMail(
    private val mailer: Mailer,
    private val admin: AdminProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun send(
        subject: String,
        text: String,
    ) {
        if (admin.emails.isEmpty()) {
            log.warn("Operator alert has no recipients: {}", subject)
            return
        }
        admin.emails.forEach { address ->
            try {
                mailer.send(MailMessage(to = address, subject = "[Truffle 운영] $subject", text = text))
            } catch (e: MailException) {
                log.warn("Operator alert was not sent: {}", e.javaClass.simpleName)
            }
        }
    }
}
