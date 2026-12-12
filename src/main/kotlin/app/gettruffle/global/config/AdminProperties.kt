package app.gettruffle.global.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("app.admin")
data class AdminProperties(
    val emails: List<String> = emptyList(),
) {
    init {
        require(emails.all { it.contains('@') && it == it.trim().lowercase() }) {
            "app.admin.emails must be lowercase email addresses"
        }
    }

    // Keeps operator addresses out of logs and startup failure messages.
    override fun toString() = "AdminProperties(emails=${emails.size})"
}
