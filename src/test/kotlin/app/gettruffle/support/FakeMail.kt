package app.gettruffle.support

import app.gettruffle.global.mail.MailMessage
import app.gettruffle.global.mail.Mailer
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import org.springframework.mail.MailSendException

@TestConfiguration(proxyBeanMethods = false)
class FakeMailConfiguration {
    @Bean
    @Primary
    fun fakeMailer() = FakeMailer()
}

// Keeps every message it is asked to send; can play a server that refuses the next one.
class FakeMailer : Mailer {
    private val sent = mutableListOf<MailMessage>()

    @Volatile
    var refuseNext = false

    // Any other failure inside send (a template or a bug), not a server answer.
    @Volatile
    var failNext: RuntimeException? = null

    // Runs inside send, so a test can look at the caller's state (an open transaction, say) at that moment.
    @Volatile
    var onSend: () -> Unit = {}

    override fun send(message: MailMessage) {
        onSend()
        failNext?.let {
            failNext = null
            throw it
        }
        if (refuseNext) {
            refuseNext = false
            throw MailSendException("550 5.7.1 recipient address rejected")
        }
        synchronized(sent) { sent += message }
    }

    fun sentTo(address: String): List<MailMessage> = synchronized(sent) { sent.filter { it.to == address } }

    fun all(): List<MailMessage> = synchronized(sent) { sent.toList() }

    fun clear() {
        synchronized(sent) { sent.clear() }
        refuseNext = false
        failNext = null
        onSend = {}
    }
}
