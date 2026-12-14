package app.gettruffle.domain.ingestion.entity

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.dto.IngestionCounts
import app.gettruffle.domain.ingestion.dto.IngestionStatus
import app.gettruffle.global.common.entity.BaseEntity
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Table
import java.time.Instant

@Entity
@Table(name = "ingestion_run")
class IngestionRun(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    val source: Source,
    @Column(nullable = false, updatable = false)
    val startedAt: Instant,
) : BaseEntity() {
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 12)
    var status: IngestionStatus = IngestionStatus.RUNNING
        protected set

    var finishedAt: Instant? = null
        protected set

    @Column(nullable = false)
    var fetched: Int = 0
        protected set

    @Column(nullable = false)
    var created: Int = 0
        protected set

    @Column(nullable = false)
    var updated: Int = 0
        protected set

    @Column(nullable = false)
    var failed: Int = 0
        protected set

    @Column(nullable = false)
    var apiCalls: Int = 0
        protected set

    @Column(length = MAX_ERROR_MESSAGE)
    var errorMessage: String? = null
        protected set

    @Column(name = "scanned")
    var scanned: Int? = null
        protected set

    val validCount: Int get() = fetched - failed

    fun succeed(
        counts: IngestionCounts,
        apiCalls: Int,
        note: String?,
        at: Instant,
        scanned: Int? = null,
    ) {
        record(counts, apiCalls)
        this.scanned = scanned
        finish(IngestionStatus.SUCCEEDED, note, at)
    }

    fun suspect(
        counts: IngestionCounts,
        apiCalls: Int,
        reason: String,
        at: Instant,
    ) {
        record(counts, apiCalls)
        finish(IngestionStatus.SUSPICIOUS, reason, at)
    }

    fun fail(
        apiCalls: Int,
        reason: String,
        at: Instant,
    ) {
        this.apiCalls = apiCalls
        finish(IngestionStatus.FAILED, reason, at)
    }

    private fun record(
        counts: IngestionCounts,
        apiCalls: Int,
    ) {
        fetched = counts.fetched
        created = counts.created
        updated = counts.updated
        failed = counts.failed
        this.apiCalls = apiCalls
    }

    private fun finish(
        status: IngestionStatus,
        message: String?,
        at: Instant,
    ) {
        check(this.status == IngestionStatus.RUNNING) { "Ingestion run $id is already ${this.status}" }
        this.status = status
        errorMessage = message?.take(MAX_ERROR_MESSAGE)
        finishedAt = at
    }

    companion object {
        const val MAX_ERROR_MESSAGE = 1000
    }
}
