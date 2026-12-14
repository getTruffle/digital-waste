package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.ingestion.dto.DailyScan
import java.time.DayOfWeek

object IngestionGuard {
    const val QUIET_WEEKDAYS = 3
    const val SURGE_MIN = 20
    const val SURGE_SHARE = 0.2

    // Closing a large share of what was open in one run may be a feed fault. The closures still apply, since being
    // listed again reopens them and blocking would leave a real mass closure stuck; this only says someone should look.
    fun closureSurge(
        closed: Int,
        openBefore: Int,
    ): String? =
        if (closed >= SURGE_MIN && closed > openBefore * SURGE_SHARE) {
            "closed $closed of $openBefore open announcements in one run"
        } else {
            null
        }

    // An incremental feed reads a few days back on every run, so weekdays in a row with nothing read at all point to a
    // feed that stopped answering rather than to quiet days. The newest days come first.
    fun silence(days: List<DailyScan>): String? {
        val weekdays = days.filter { it.getDay().dayOfWeek !in WEEKEND }.take(QUIET_WEEKDAYS)
        if (weekdays.size < QUIET_WEEKDAYS) return null
        // Rows read on any day in that span, a weekend included, mean the feed is answering.
        val since = weekdays.last().getDay()
        if (days.any { !it.getDay().isBefore(since) && it.getScanned() > 0 }) return null
        val span = "${weekdays.last().getDay()} to ${weekdays.first().getDay()}"
        return "no rows read on $QUIET_WEEKDAYS weekdays in a row ($span)"
    }

    private val WEEKEND = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)

    // A feed that suddenly returns nothing or far less is more likely broken than emptied, so nothing is applied.
    fun suspicion(
        valid: Int,
        previousValid: Int?,
        dropThreshold: Double,
    ): String? =
        when {
            valid == 0 -> {
                "no valid announcements"
            }

            previousValid != null && valid < previousValid * (1 - dropThreshold) -> {
                "valid announcements dropped from $previousValid to $valid"
            }

            else -> {
                null
            }
        }
}
