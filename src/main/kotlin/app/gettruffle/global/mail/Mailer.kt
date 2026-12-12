package app.gettruffle.global.mail

fun interface Mailer {
    fun send(message: MailMessage)
}

data class MailMessage(
    val to: String,
    val subject: String,
    val text: String,
    val html: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    // Keeps recipient addresses out of logs and exception messages.
    override fun toString() = "MailMessage(subject=$subject)"
}
