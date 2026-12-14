package app.gettruffle.domain.analysis.repository

import app.gettruffle.domain.analysis.entity.AnnouncementAnalysis
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// The queue reads announcement rows directly: enqueueing and ordering by deadline need the content hash and dates of
// every open announcement, which would otherwise mean loading them all through the announcement service.
interface AnnouncementAnalysisRepository : JpaRepository<AnnouncementAnalysis, UUID> {
    // Closed announcements are left out: the daily call cap is spent on what people can still apply to.
    @Modifying
    @Query(
        value = """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, flags, created_at, updated_at
            )
            select uuidv7(), a.id, a.content_hash, :promptVersion, 'PENDING', 0, cast(:flags as jsonb), :now, :now
            from announcement a
            where (a.apply_end_date is null or a.apply_end_date >= :today) and a.closed_on is null
            on conflict (announcement_id, content_hash, prompt_version) do nothing
        """,
        nativeQuery = true,
    )
    fun enqueue(
        promptVersion: String,
        flags: String,
        today: LocalDate,
        now: Instant,
    ): Int

    // Claims rows of the current content and prompt whose announcement is still open, nearest deadline first, and
    // takes back runs whose lease ran out. The attempt count doubles as a fencing token for the later write.
    @Query(
        value = """
            with picked as (
                select aa.id
                from announcement_analysis aa
                join announcement a on a.id = aa.announcement_id and a.content_hash = aa.content_hash
                where aa.prompt_version = :promptVersion
                  and aa.attempts < :maxAttempts
                  and (a.apply_end_date is null or a.apply_end_date >= :today) and a.closed_on is null
                  and (
                      (aa.status = 'PENDING' and (aa.lease_until is null or aa.lease_until <= :now))
                      or (aa.status = 'RUNNING' and aa.lease_until <= :now)
                  )
                order by a.apply_end_date asc nulls last, aa.created_at asc, aa.id asc
                limit :limit
                for update of aa skip locked
            )
            update announcement_analysis aa
            set status = 'RUNNING', lease_until = :leaseUntil, attempts = aa.attempts + 1, updated_at = :now
            from picked
            where aa.id = picked.id
            returning aa.id
        """,
        nativeQuery = true,
    )
    fun claim(
        promptVersion: String,
        limit: Int,
        maxAttempts: Int,
        today: LocalDate,
        now: Instant,
        leaseUntil: Instant,
    ): List<UUID>

    // The successful real analysis per announcement: one of the current content, the active prompt version first (so a
    // rolled-back prompt takes effect), or one of earlier content only while the current content is still queued under
    // the active version, the only one the worker claims. Once that re-analysis has failed, or when only another
    // version is left queued, the old summary is withdrawn rather than shown against a text it no longer describes.
    @Query(
        value = """
            select distinct on (aa.announcement_id) aa.*
            from announcement_analysis aa
            join announcement a on a.id = aa.announcement_id
            where aa.announcement_id in (:announcementIds) and aa.status = 'SUCCEEDED' and aa.model <> :stubModel
              and (
                  aa.content_hash = a.content_hash
                  or exists (
                      select 1 from announcement_analysis cur
                      where cur.announcement_id = a.id and cur.content_hash = a.content_hash
                        and cur.prompt_version = :promptVersion and cur.status in ('PENDING', 'RUNNING')
                  )
              )
            order by aa.announcement_id, (aa.content_hash = a.content_hash) desc,
                     (aa.prompt_version = :promptVersion) desc, aa.completed_at desc, aa.id desc
        """,
        nativeQuery = true,
    )
    fun findLatestSucceeded(
        announcementIds: Collection<UUID>,
        stubModel: String,
        promptVersion: String,
    ): List<AnnouncementAnalysis>

    // Successful real analyses of the current text checked by an older evidence check; none recorded counts as the first.
    @Query(
        value = """
            select aa.*
            from announcement_analysis aa
            join announcement a on a.id = aa.announcement_id and a.content_hash = aa.content_hash
            where aa.status = 'SUCCEEDED' and aa.model <> :stubModel
              and coalesce(cast(aa.flags ->> 'evidenceCheckVersion' as integer), 1) < :version
            order by aa.id
            limit :limit
        """,
        nativeQuery = true,
    )
    fun findCheckedBefore(
        version: Int,
        stubModel: String,
        limit: Int,
    ): List<AnnouncementAnalysis>

    // A row's text never changes (new text gets a new row), so only the status is checked.
    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set summary = cast(:summary as jsonb), conditions = cast(:conditions as jsonb),
                flags = cast(:flags as jsonb), updated_at = :now
            where id = :id and status = 'SUCCEEDED'
        """,
        nativeQuery = true,
    )
    fun recordRecheck(
        id: UUID,
        summary: String?,
        conditions: String?,
        flags: String,
        now: Instant,
    ): Int

    // Stub results say nothing (every condition AMBIGUOUS), so once a real provider is active they go back in the
    // queue instead of standing in for an analysis under the same prompt version.
    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'PENDING', attempts = 0, lease_until = null, summary = null, conditions = null,
                failure_reason = null, last_error = null, model = null, input_tokens = null, output_tokens = null,
                latency_ms = null, completed_at = null, updated_at = :now
            where model = :stubModel and prompt_version = :promptVersion
        """,
        nativeQuery = true,
    )
    fun requeueStub(
        stubModel: String,
        promptVersion: String,
        now: Instant,
    ): Int

    // Stub rows of other prompt versions would never be claimed again and must not stand in as a "previous result".
    @Modifying
    @Query(
        value = "delete from announcement_analysis where model = :stubModel and prompt_version <> :promptVersion",
        nativeQuery = true,
    )
    fun deleteOtherStubVersions(
        stubModel: String,
        promptVersion: String,
    ): Int

    // A run that used its last attempt and then lost its lease (crash, restart) would otherwise stay RUNNING.
    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'FAILED', failure_reason = 'LEASE_EXPIRED', lease_until = null, completed_at = :now,
                updated_at = :now
            where status = 'RUNNING' and lease_until <= :now and attempts >= :maxAttempts
        """,
        nativeQuery = true,
    )
    fun expireExhausted(
        maxAttempts: Int,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'SUCCEEDED', lease_until = null, failure_reason = null, last_error = null,
                summary = cast(:summary as jsonb), conditions = cast(:conditions as jsonb), flags = cast(:flags as jsonb),
                model = :model, input_tokens = :inputTokens, output_tokens = :outputTokens, latency_ms = :latencyMs,
                completed_at = :now, updated_at = :now
            where id = :id and status = 'RUNNING' and attempts = :attempts
        """,
        nativeQuery = true,
    )
    fun succeed(
        id: UUID,
        attempts: Int,
        summary: String,
        conditions: String,
        flags: String,
        model: String,
        inputTokens: Int,
        outputTokens: Int,
        latencyMs: Int,
        now: Instant,
    ): Int

    // The attempt is given back: a busy provider says nothing about this announcement.
    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'PENDING', attempts = attempts - 1, lease_until = :retryAt, failure_reason = :reason,
                last_error = :error, updated_at = :now
            where id = :id and status = 'RUNNING' and attempts = :attempts
        """,
        nativeQuery = true,
    )
    fun release(
        id: UUID,
        attempts: Int,
        reason: String,
        error: String,
        retryAt: Instant,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'PENDING', lease_until = :retryAt, failure_reason = :reason, last_error = :error,
                model = :model, latency_ms = :latencyMs, updated_at = :now
            where id = :id and status = 'RUNNING' and attempts = :attempts
        """,
        nativeQuery = true,
    )
    fun retryLater(
        id: UUID,
        attempts: Int,
        reason: String,
        error: String,
        model: String?,
        latencyMs: Int,
        retryAt: Instant,
        now: Instant,
    ): Int

    @Modifying
    @Query(
        value = """
            update announcement_analysis
            set status = 'FAILED', lease_until = null, failure_reason = :reason, last_error = :error,
                model = :model, latency_ms = :latencyMs, completed_at = :now, updated_at = :now
            where id = :id and status = 'RUNNING' and attempts = :attempts
        """,
        nativeQuery = true,
    )
    fun fail(
        id: UUID,
        attempts: Int,
        reason: String,
        error: String,
        model: String?,
        latencyMs: Int,
        now: Instant,
    ): Int

    // A row is superseded once a real analysis of the announcement's current text finished after it; it goes when
    // that happened before the cutoff. Rows still queued or running are left to the worker.
    @Modifying
    @Query(
        value = """
            delete from announcement_analysis
            where id in (
                select old.id
                from announcement_analysis old
                join announcement a on a.id = old.announcement_id
                where old.status in ('SUCCEEDED', 'FAILED')
                  and exists (
                      select 1 from announcement_analysis cur
                      where cur.announcement_id = old.announcement_id and cur.id <> old.id
                        and cur.content_hash = a.content_hash and cur.status = 'SUCCEEDED'
                        and cur.model <> :stubModel and cur.completed_at < :cutoff
                        and coalesce(old.completed_at, old.updated_at) < cur.completed_at
                  )
                order by old.created_at
                limit :limit
            )
        """,
        nativeQuery = true,
    )
    fun deleteSupersededBefore(
        cutoff: Instant,
        stubModel: String,
        limit: Int,
    ): Int
}
