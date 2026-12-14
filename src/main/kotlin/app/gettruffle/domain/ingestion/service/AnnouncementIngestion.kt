package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.dto.UpsertOutcome
import app.gettruffle.domain.announcement.service.AnnouncementUpserts
import app.gettruffle.domain.ingestion.client.AnnouncementSource
import app.gettruffle.domain.ingestion.client.SourceBatch
import app.gettruffle.domain.ingestion.client.SourceFetchException
import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.domain.ingestion.dto.GuardBaseline
import app.gettruffle.domain.ingestion.dto.IngestionCounts
import app.gettruffle.domain.ingestion.dto.IngestionStart
import app.gettruffle.global.common.time.SEOUL
import app.gettruffle.global.common.time.todayInSeoul
import app.gettruffle.global.mail.AdminMail
import org.slf4j.LoggerFactory
import org.springframework.core.task.TaskExecutor
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Service
class AnnouncementIngestion(
    private val sources: List<AnnouncementSource>,
    private val runs: IngestionRuns,
    private val upserts: AnnouncementUpserts,
    private val adminMail: AdminMail,
    private val properties: IngestionProperties,
    private val ingestionExecutor: TaskExecutor,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val running: MutableSet<Source> = ConcurrentHashMap.newKeySet()
    private val silenceAlertedOn = ConcurrentHashMap<Source, LocalDate>()

    fun runAll() {
        val today = clock.todayInSeoul().dayOfWeek
        sources.filter { it.enabled && !it.configured && today in it.runOn }.forEach { missingKey(it.source) }
        configured().filter { today in it.runOn }.forEach { source ->
            if (!running.add(source.source)) {
                log.info("Ingestion skipped, already running: source={}", source.source)
                return@forEach
            }
            try {
                execute(source, runs.start(source.source).id)
            } catch (e: RuntimeException) {
                // A source whose run could not even be recorded must not cost the sources after it their daily run.
                log.error("Ingestion could not be recorded: source={}", source.source, e)
            } finally {
                running.remove(source.source)
            }
        }
    }

    fun start(source: Source): IngestionStart {
        val target = configured().firstOrNull { it.source == source } ?: return IngestionStart.Unavailable
        if (!running.add(source)) return IngestionStart.AlreadyRunning
        try {
            val run = runs.start(source)
            ingestionExecutor.execute {
                try {
                    execute(target, run.id)
                } finally {
                    running.remove(source)
                }
            }
            return IngestionStart.Started(run)
        } catch (e: RuntimeException) {
            running.remove(source)
            throw e
        }
    }

    private fun configured(): List<AnnouncementSource> {
        val active = sources.filter { it.configured }
        check(active.map { it.source }.toSet().size == active.size) { "Two configured sources share one Source value" }
        return active
    }

    private fun execute(
        source: AnnouncementSource,
        runId: UUID,
    ) {
        val started = clock.instant()
        val applied =
            try {
                val batch = source.fetch()
                val baseline = if (source.incremental) null else runs.baseline(source.source)
                val reason = if (source.incremental) null else suspicion(source.source, batch, baseline)
                if (reason == null) {
                    apply(source.source, runId, batch, started, baseline?.takeIf { it.suspicious })
                    batch
                } else {
                    runs.suspect(
                        runId,
                        IngestionCounts(batch.fetched, 0, 0, batch.rejectedIds.size),
                        batch.apiCalls,
                        reason,
                    )
                    log.warn("Ingestion suspicious, nothing applied: source={} reason={}", source.source, reason)
                    alert(source.source, "이상치 감지 (아무것도 반영하지 않음)", reason, batch.fetched, batch.apiCalls)
                    null
                }
            } catch (e: SourceFetchException) {
                val reason = e.message.orEmpty()
                runs.fail(runId, e.apiCalls, reason)
                log.warn("Ingestion failed: source={} reason={}", source.source, reason)
                alert(source.source, "수집 실패", reason, 0, e.apiCalls)
                null
            } catch (e: RuntimeException) {
                runs.fail(runId, 0, "unexpected ${e.javaClass.simpleName}")
                log.error("Ingestion failed unexpectedly: source={}", source.source, e)
                alert(source.source, "수집 실패", "unexpected ${e.javaClass.simpleName}", 0, 0)
                null
            }
        // The run is already recorded, so a problem here must neither reopen it nor stop the sources after this one.
        if (applied != null && source.incremental) {
            try {
                checkSilence(source.source, applied)
            } catch (e: RuntimeException) {
                log.warn("Silence check failed: source={} error={}", source.source, e.javaClass.simpleName)
            }
        }
    }

    private fun suspicion(
        source: Source,
        batch: SourceBatch,
        baseline: GuardBaseline?,
    ): String? =
        IngestionGuard.suspicion(
            batch.drafts.size,
            baseline?.validCount,
            baseline?.let {
                upserts.endedSince(
                    source,
                    it.startedAt,
                    batch.drafts.map { d ->
                        d.externalId
                    },
                )
            } ?: 0,
            properties.dropThreshold,
        )

    // Each announcement commits on its own, so one bad row never rolls back the rest of the run.
    private fun apply(
        source: Source,
        runId: UUID,
        batch: SourceBatch,
        started: Instant,
        afterSuspicious: GuardBaseline?,
    ) {
        var created = 0
        var updated = 0
        val failedIds = batch.rejectedIds.toMutableList()
        batch.drafts.forEach { draft ->
            try {
                when (upserts.upsert(draft)) {
                    UpsertOutcome.CREATED -> created++
                    UpsertOutcome.UPDATED -> updated++
                    UpsertOutcome.UNCHANGED -> Unit
                }
            } catch (e: RuntimeException) {
                failedIds += draft.externalId
                log.warn(
                    "Announcement upsert failed: source={} externalId={} error={}",
                    source,
                    draft.externalId,
                    e.javaClass.simpleName,
                )
            }
        }
        // Every row failing to save points at the database or the schema, not the feed: the run is a failure and someone
        // hears of it, rather than a "success" that repeats quietly every day. Closures wait for a run that saved.
        val saveFailures = failedIds.size - batch.rejectedIds.size
        if (batch.drafts.isNotEmpty() && saveFailures == batch.drafts.size) {
            val reason = "every announcement failed to save (${batch.drafts.size})"
            // The run record keeps a sample of the public external ids, as for a partly failed run.
            runs.fail(runId, batch.apiCalls, listOfNotNull(reason, failureNote(failedIds)).joinToString("; "))
            log.warn("Ingestion saved nothing: source={} reason={}", source, reason)
            alert(source, "수집 실패 (저장 전부 실패)", reason, batch.fetched, batch.apiCalls)
            return
        }
        val closureNote = close(source, batch)
        val counts = IngestionCounts(batch.fetched, created, updated, failedIds.size)
        // Back near the success before the suspicious run, the drop was a one-off; otherwise this run confirms it.
        val recovered =
            afterSuspicious?.succeededBefore?.let { batch.drafts.size >= it * (1 - properties.dropThreshold) } == true
        val confirmed =
            when {
                afterSuspicious == null -> null
                recovered -> "recovered after a suspicious run: ${batch.drafts.size} valid"
                else -> "applied after a suspicious run: ${batch.drafts.size} valid"
            }
        val note = listOfNotNull(failureNote(failedIds), closureNote, confirmed).joinToString("; ").ifEmpty { null }
        runs.succeed(runId, counts, batch.apiCalls, note, batch.scanned)
        // The suspicious run held everything back; say that this one went in, and whether the count came back.
        confirmed?.let {
            val subject = if (recovered) "이상치 뒤 회복 (반영함)" else "이상치 다음 실행 반영함 (직전 이상치 건수 기준)"
            alert(source, subject, it, batch.fetched, batch.apiCalls)
        }
        log.info(
            "Ingestion finished: source={} fetched={} created={} updated={} failed={} apiCalls={} tookMs={}",
            source,
            counts.fetched,
            counts.created,
            counts.updated,
            counts.failed,
            batch.apiCalls,
            Duration.between(started, clock.instant()).toMillis(),
        )
    }

    // The rows are already applied, so a closure problem is a note on a successful run, not a failed one.
    private fun close(
        source: Source,
        batch: SourceBatch,
    ): String? {
        if (batch.closedIds.isEmpty()) return null
        return try {
            val openBefore = upserts.openCount(source)
            val closed = upserts.markClosed(source, batch.closedIds)
            if (closed == 0) return null
            log.info("Announcements closed by source: source={} closed={}", source, closed)
            IngestionGuard.closureSurge(closed, openBefore)?.let {
                alert(source, "마감 급증 (반영함, 다시 목록에 나오면 풀림)", it, batch.fetched, batch.apiCalls)
            }
            "closed by source: $closed"
        } catch (e: RuntimeException) {
            log.warn("Closing announcements failed: source={} error={}", source, e.javaClass.simpleName)
            "closures failed: ${e.javaClass.simpleName}"
        }
    }

    // The guard is skipped for incremental sources, so this is what notices one that silently stopped answering.
    // Once per Seoul day per source; OpsAlerts takes this over in M5.
    private fun checkSilence(
        source: Source,
        batch: SourceBatch,
    ) {
        val reason = IngestionGuard.silence(runs.scannedByDay(source)) ?: return
        val today = clock.todayInSeoul()
        if (silenceAlertedOn.put(source, today) == today) return
        log.warn("Incremental source read nothing for weekdays: source={} reason={}", source, reason)
        alert(source, "원본 0건 지속 (조용한 고장 의심, 반영은 계속)", reason, batch.fetched, batch.apiCalls)
    }

    // An enabled source without a key would otherwise stop collecting without anyone noticing.
    private fun missingKey(source: Source) {
        log.warn("Ingestion skipped, source has no API key: source={}", source)
        adminMail.send(
            "수집 건너뜀 (API 키 없음): ${source.sourceName}",
            """
            단계: 수집
            출처: ${source.name}
            결과: 건너뜀
            사유: 출처가 켜져 있지만 API 키가 설정되지 않았습니다
            시각: ${clock.instant()}
            """.trimIndent(),
        )
    }

    private fun failureNote(failedIds: List<String>): String? {
        if (failedIds.isEmpty()) return null
        val shown = failedIds.take(FAILURE_SAMPLE)
        val more = if (failedIds.size > shown.size) " (+${failedIds.size - shown.size} more)" else ""
        return "failed external ids: ${shown.joinToString()}$more"
    }

    private fun alert(
        source: Source,
        title: String,
        reason: String,
        fetched: Int,
        apiCalls: Int,
    ) = adminMail.send(
        "$title: ${source.sourceName}",
        """
        단계: 수집
        출처: ${source.name}
        결과: $title
        사유: $reason
        가져온 항목: $fetched
        API 호출: $apiCalls
        시각: ${clock.instant()}
        """.trimIndent(),
    )

    private companion object {
        const val FAILURE_SAMPLE = 20
    }
}
