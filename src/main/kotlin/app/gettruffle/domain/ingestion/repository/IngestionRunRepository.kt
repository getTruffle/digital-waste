package app.gettruffle.domain.ingestion.repository

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.ingestion.dto.DailyScan
import app.gettruffle.domain.ingestion.dto.IngestionStatus
import app.gettruffle.domain.ingestion.entity.IngestionRun
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.util.UUID

interface IngestionRunRepository : JpaRepository<IngestionRun, UUID> {
    fun findAllByOrderByStartedAtDesc(pageable: Pageable): Page<IngestionRun>

    fun findAllBySourceAndStatus(
        source: Source,
        status: IngestionStatus,
    ): List<IngestionRun>

    // Finished runs that kept at least one valid announcement, newest first.
    @Query(
        """
            select r from IngestionRun r
            where r.source = :source and r.status in :statuses and r.fetched > r.failed
            order by r.startedAt desc
        """,
    )
    fun findCounted(
        source: Source,
        statuses: Collection<IngestionStatus>,
        pageable: Pageable,
    ): List<IngestionRun>

    @Modifying
    @Query(
        value = """
            delete from ingestion_run
            where id in (select id from ingestion_run where started_at < :cutoff order by started_at limit :limit)
        """,
        nativeQuery = true,
    )
    fun deleteStartedBefore(
        cutoff: Instant,
        limit: Int,
    ): Int

    @Query(
        value = """
            select cast(started_at at time zone 'Asia/Seoul' as date) as day, sum(scanned) as scanned
            from ingestion_run
            where source = :source and status = 'SUCCEEDED' and scanned is not null and started_at >= :since
            group by 1
            order by 1 desc
        """,
        nativeQuery = true,
    )
    fun scannedByDay(
        source: String,
        since: Instant,
    ): List<DailyScan>
}
