package app.gettruffle.global.ratelimit

import app.gettruffle.global.config.WebProperties
import org.springframework.stereotype.Component
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

// Caps sign-in flow requests per client address so one machine cannot spray magic links at many inboxes.
@Component
class AuthRateLimiter(
    private val web: WebProperties,
    private val clock: Clock,
) {
    private val recent = ConcurrentHashMap<String, ArrayDeque<Instant>>()

    fun tryAcquire(address: String): Long? {
        val limit = web.authRateLimit
        val now = clock.instant()
        var wait: Long? = null
        recent.compute(address) { _, times ->
            val window = times ?: ArrayDeque()
            while (window.isNotEmpty() && !window.first().plus(limit.window).isAfter(now)) window.removeFirst()
            if (window.size < limit.maxRequests) {
                window.addLast(now)
            } else {
                wait = (Duration.between(now, window.first().plus(limit.window)).toMillis() + 999) / 1000
            }
            // Dropping empty windows keeps idle addresses from costing memory.
            window.ifEmpty { null }
        }
        return wait
    }

    fun reset() = recent.clear()
}
