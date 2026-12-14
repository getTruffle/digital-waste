package app.gettruffle.domain.ingestion.dto

import app.gettruffle.domain.announcement.dto.Source
import com.fasterxml.jackson.annotation.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class IngestionStatus {
    RUNNING,
    SUCCEEDED,
    SUSPICIOUS,
    FAILED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

data class IngestionCounts(
    val fetched: Int,
    val created: Int,
    val updated: Int,
    val failed: Int,
)

data class IngestionRunResponse(
    val id: UUID,
    val source: Source,
    val status: IngestionStatus,
    val startedAt: Instant,
    val finishedAt: Instant?,
    val fetched: Int,
    val created: Int,
    val updated: Int,
    val failed: Int,
    val apiCalls: Int,
    val errorMessage: String?,
)

// What a new batch is compared with: the latest run that finished with counts, suspicious or not, so a drop the next
// run confirms is applied instead of blocking the source until the old count comes back. After a suspicious run,
// the success before it tells a recovery from a confirmed drop.
data class GuardBaseline(
    val validCount: Int,
    val startedAt: Instant,
    val suspicious: Boolean,
    val succeededBefore: Int? = null,
)

sealed interface IngestionStart {
    data class Started(
        val run: IngestionRunResponse,
    ) : IngestionStart

    data object AlreadyRunning : IngestionStart

    data object Unavailable : IngestionStart
}

// Native projection: rows an incremental source read on one Seoul day.
interface DailyScan {
    fun getDay(): LocalDate

    fun getScanned(): Long
}
