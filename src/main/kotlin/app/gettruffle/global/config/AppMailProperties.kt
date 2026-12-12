package app.gettruffle.global.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties("app.mail")
data class AppMailProperties(
    val from: String,
) {
    init {
        require(from.isNotBlank()) { "app.mail.from must not be blank" }
    }
}
