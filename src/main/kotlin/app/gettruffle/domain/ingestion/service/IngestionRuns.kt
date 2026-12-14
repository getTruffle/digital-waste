package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.dto.DailyScan
import app.gettruffle.domain.ingestion.dto.GuardBaseline
import app.gettruffle.domain.ingestion.dto.IngestionCounts
import app.gettruffle.domain.ingestion.dto.IngestionRunResponse
import app.gettruffle.domain.ingestion.dto.IngestionStatus
import app.gettruffle.domain.ingestion.entity.IngestionRun
import app.gettruffle.domain.ingestion.repository.IngestionRunRepository
import app.gettruffle.global.common.response.PageResponse
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.Duration
import java.util.UUID

@Service
class IngestionRuns(
    private val runs: IngestionRunRepository,
    private val clock: Clock,
) {
    // Callers hold the per-source lock, so any RUNNING row left for the source is from a process that died.
    @Transactional
    fun start(source: Source): IngestionRunResponse {
        val now = clock.instant()
        runs.findAllBySourceAndStatus(source, IngestionStatus.RUNNING).forEach {
            it.fail(it.apiCalls, "interrupted before finishing", now)
        }
        return runs.save(IngestionRun(source, now)).toResponse()
    }

    @Transactional
    fun succeed(
        id: UUID,
        counts: IngestionCounts,
        apiCalls: Int,
        note: String?,
        scanned: Int? = null,
    ) = require(id).succeed(counts, apiCalls, note, clock.instant(), scanned)

    // Rows read per Seoul day by a source's successful runs over the last two weeks, newest day first.
    @Transactional(readOnly = true)
    fun scannedByDay(source: Source): List<DailyScan> =
        runs.scannedByDay(source.name, clock.instant().minus(SCAN_WINDOW))

    @Transactional
    fun suspect(
        id: UUID,
        counts: IngestionCounts,
        apiCalls: Int,
        reason: String,
    ) = require(id).suspect(counts, apiCalls, reason, clock.instant())

    @Transactional
    fun fail(
        id: UUID,
        apiCalls: Int,
        reason: String,
    ) = require(id).fail(apiCalls, reason, clock.instant())

    @Transactional(readOnly = true)
    fun baseline(source: Source): GuardBaseline? =
        runs.findFirstBySourceAndStatusInOrderByStartedAtDesc(source, FINISHED_WITH_COUNTS)?.let {
            GuardBaseline(it.validCount, it.startedAt, it.status == IngestionStatus.SUSPICIOUS)
        }

    @Transactional(readOnly = true)
    fun list(
        page: Int,
        size: Int,
    ): PageResponse<IngestionRunResponse> =
        PageResponse.of(runs.findAllByOrderByStartedAtDesc(PageRequest.of(page, size))) { it.toResponse() }

    private fun require(id: UUID): IngestionRun = checkNotNull(runs.findByIdOrNull(id)) { "Ingestion run $id is gone" }

    private fun IngestionRun.toResponse() =
        IngestionRunResponse(
            id = id,
            source = source,
            status = status,
            startedAt = startedAt,
            finishedAt = finishedAt,
            fetched = fetched,
            created = created,
            updated = updated,
            failed = failed,
            apiCalls = apiCalls,
            errorMessage = errorMessage,
        )

    private companion object {
        val SCAN_WINDOW: Duration = Duration.ofDays(14)
        val FINISHED_WITH_COUNTS = setOf(IngestionStatus.SUCCEEDED, IngestionStatus.SUSPICIOUS)
    }
}
