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
