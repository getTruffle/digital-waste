package app.gettruffle.global.security

import org.springframework.security.core.Authentication

fun interface SessionAuthenticator {
    fun authenticate(token: String): Authentication?
}
