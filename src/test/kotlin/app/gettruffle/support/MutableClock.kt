package app.gettruffle.support

import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

val DEFAULT_NOW: Instant = Instant.parse("2026-12-14T00:00:00Z")

class MutableClock private constructor(
    private val current: AtomicReference<Instant>,
    private val zone: ZoneId,
) : Clock() {
    constructor(start: Instant) : this(AtomicReference(start), ZoneOffset.UTC)

    fun set(instant: Instant) = current.set(instant)

    fun advance(duration: Duration) {
        current.updateAndGet { it.plus(duration) }
    }

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)

    override fun instant(): Instant = current.get()
}

@TestConfiguration(proxyBeanMethods = false)
class MutableClockConfiguration {
    @Bean
    @Primary
    fun mutableClock() = MutableClock(DEFAULT_NOW)
}
