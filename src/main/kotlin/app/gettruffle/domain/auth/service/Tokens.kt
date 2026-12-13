package app.gettruffle.domain.auth.service

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

internal object Tokens {
    private const val BYTES = 32
    private val random = SecureRandom()

    fun random(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(BYTES).also(random::nextBytes))

    fun hash(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
}
