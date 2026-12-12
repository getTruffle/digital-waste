package app.gettruffle.domain.ingestion.service

object IngestionGuard {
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
