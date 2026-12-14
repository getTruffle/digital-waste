package app.gettruffle.domain.ingestion.service

import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.service.AnnouncementUpserts
import app.gettruffle.domain.ingestion.client.SourceBatch
import app.gettruffle.domain.ingestion.client.SourceFetchException
import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.domain.ingestion.dto.DailyScan
import app.gettruffle.domain.ingestion.dto.IngestionCounts
import app.gettruffle.domain.ingestion.dto.IngestionRunResponse
import app.gettruffle.domain.ingestion.dto.IngestionStart
import app.gettruffle.domain.ingestion.repository.IngestionRunRepository
import app.gettruffle.global.mail.AdminMail
import app.gettruffle.support.DEFAULT_NOW
import app.gettruffle.support.FakeAnnouncementSource
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.bizinfoBatch
import app.gettruffle.support.bizinfoEventBatch
import app.gettruffle.support.draft
import app.gettruffle.support.gov24Batch
import app.gettruffle.support.kStartupBatch
import app.gettruffle.support.socialEnterpriseBatch
import app.gettruffle.support.subsidyBatch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.core.task.SyncTaskExecutor
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AnnouncementIngestionTest : IntegrationTest() {
    @Autowired
    private lateinit var ingestion: AnnouncementIngestion

    @Autowired
    private lateinit var realRuns: IngestionRuns

    @Autowired
    private lateinit var runRepository: IngestionRunRepository

    @Autowired
    private lateinit var upserts: AnnouncementUpserts

    @Autowired
    private lateinit var adminMail: AdminMail

    @Autowired
    private lateinit var properties: IngestionProperties

    @Test
    fun `같은 응답을 두 번 수집해도 공고는 중복되지 않고 두 번째는 바뀐 것이 없다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(132, count("select count(*) from announcement"))
        assertEquals(132, count("select count(distinct (source, external_id)) from announcement"))
        val runs = runs()
        assertEquals(listOf("SUCCEEDED", "SUCCEEDED"), runs.map { it.status })
        assertEquals(Counts(132, 132, 0, 0, 1), runs[0].counts)
        assertEquals(Counts(132, 0, 0, 0, 1), runs[1].counts)
        assertTrue(mailer.all().isEmpty())
    }

    @Test
    fun `기업마당 응답도 두 번 수집해 중복이 없다`() {
        fakeSource.source = Source.BIZINFO
        val pages =
            listOf(bizinfoBatch("bizinfo/announcements-all.json"), bizinfoBatch("bizinfo/announcements-all-page2.json"))
        fakeSource.next = SourceBatch(pages.flatMap { it.drafts }, emptyList(), 2)

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(1056, count("select count(*) from announcement where source = 'BIZINFO'"))
        assertEquals(1056, count("select count(distinct external_id) from announcement"))
        assertEquals(listOf(Counts(1056, 1056, 0, 0, 2), Counts(1056, 0, 0, 0, 2)), runs().map { it.counts })
    }

    @Test
    fun `기업마당 행사정보도 두 번 수집해 중복이 없다`() {
        fakeSource.source = Source.BIZINFO_EVENT
        fakeSource.next = bizinfoEventBatch("bizinfo-event/events-page1.json")

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(73, count("select count(*) from announcement where source = 'BIZINFO_EVENT'"))
        assertEquals(listOf(Counts(73, 73, 0, 0, 1), Counts(73, 0, 0, 0, 1)), runs().map { it.counts })
    }

    @Test
    fun `사회적기업진흥원 공고도 두 번 수집해 중복이 없다`() {
        fakeSource.source = Source.SOCIAL_ENTERPRISE
        fakeSource.next = socialEnterpriseBatch("social-enterprise/announcements-page1.json")

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(60, count("select count(*) from announcement where source = 'SOCIAL_ENTERPRISE'"))
        assertEquals(listOf(Counts(60, 60, 0, 0, 1), Counts(60, 0, 0, 0, 1)), runs().map { it.counts })
    }

    @Test
    fun `보조금24 응답도 두 번 수집해 중복이 없다`() {
        fakeSource.source = Source.GOV24
        fakeSource.next = gov24Batch()

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(32, count("select count(*) from announcement where source = 'GOV24'"))
        assertEquals(32, count("select count(distinct external_id) from announcement"))
        assertEquals(listOf(Counts(32, 32, 0, 0, 3), Counts(32, 0, 0, 0, 3)), runs().map { it.counts })
    }

    @Test
    fun `주 1회 출처는 지정한 요일에만 매일 실행에 들어간다`() {
        fakeSource.runOn = setOf(DayOfWeek.MONDAY)
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        clock.advance(Duration.ofDays(6))
        ingestion.runAll()

        assertEquals(2, fakeSource.calls.get())
        assertEquals(2, runs().size)
    }

    @Test
    fun `수동 실행은 요일과 관계없이 시작한다`() {
        fakeSource.runOn = setOf(DayOfWeek.SUNDAY)
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)

        val result = ingestion.start(Source.K_STARTUP)

        assertTrue(result is IngestionStart.Started)
        assertEquals(1, fakeSource.calls.get())
    }

    @Test
    fun `내용이 바뀐 공고만 갱신으로 센다`() {
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1"), draft(externalId = "2")), emptyList(), 1)
        ingestion.runAll()

        fakeSource.next =
            SourceBatch(listOf(draft(externalId = "1"), draft(externalId = "2", bodyText = "모집 인원 변경")), emptyList(), 1)
        ingestion.runAll()

        assertEquals(Counts(2, 0, 1, 0, 1), runs()[1].counts)
    }

    @Test
    fun `직전 성공보다 절반 넘게 줄면 아무것도 바꾸지 않고 관리자에게 알린다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")
        ingestion.runAll()
        val before = snapshot()

        fakeSource.next =
            SourceBatch(
                kStartupBatch("kstartup/announcements-open.json").drafts.map { it.copy(bodyText = "바뀐 본문") },
                emptyList(),
                1,
            )
        ingestion.runAll()

        val run = runs()[1]
        assertEquals("SUSPICIOUS", run.status)
        assertEquals("valid announcements dropped from 132 to 20", run.errorMessage)
        assertEquals(Counts(20, 0, 0, 0, 1), run.counts)
        assertEquals(before, snapshot())
        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue(alert.subject.contains("이상치"))
        assertTrue(alert.text.contains("valid announcements dropped from 132 to 20"))
    }

    @Test
    fun `급감이 다음 실행에도 이어지면 직전 이상치 건수를 기준으로 반영하고 알린다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")
        ingestion.runAll()
        val dropped =
            SourceBatch(
                kStartupBatch("kstartup/announcements-open.json").drafts.map { it.copy(bodyText = "바뀐 본문") },
                emptyList(),
                1,
            )
        fakeSource.next = dropped
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUSPICIOUS", "SUCCEEDED"), runs().map { it.status })
        assertEquals(Counts(20, 0, 20, 0, 1), runs()[2].counts)
        assertEquals("applied after a suspicious run: 20 valid", runs()[2].errorMessage)
        assertEquals(20, count("select count(*) from announcement where body_text = '바뀐 본문'"))
        val alerts = mailer.sentTo("ops@gettruffle.app")
        assertEquals(2, alerts.size)
        assertTrue(alerts[1].subject.contains("이상치 다음 실행 반영함"))

        // The baseline is now the applied run, so the next normal run is quiet.
        mailer.clear()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        assertEquals("SUCCEEDED", runs()[3].status)
        assertNull(runs()[3].errorMessage)
        assertTrue(mailer.all().isEmpty())
    }

    @Test
    fun `이상치 다음 실행이 원래 건수로 돌아오면 회복으로 반영하고 알린다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")
        ingestion.runAll()
        val full = fakeSource.next
        fakeSource.next = kStartupBatch("kstartup/announcements-open.json")
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        fakeSource.next = full
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUSPICIOUS", "SUCCEEDED"), runs().map { it.status })
        assertEquals("recovered after a suspicious run: 132 valid", runs()[2].errorMessage)
        val subjects = mailer.sentTo("ops@gettruffle.app").map { it.subject }
        assertTrue(subjects[1].contains("이상치 뒤 회복"))
    }

    @Test
    fun `이상치와 같은 날 다시 실행하면 급감을 확정하지 않고 다음 날 실행이 확정한다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")
        ingestion.runAll()
        fakeSource.next = kStartupBatch("kstartup/announcements-open.json")
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        clock.advance(Duration.ofMinutes(10))
        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUSPICIOUS", "SUSPICIOUS"), runs().map { it.status })
        assertTrue(checkNotNull(runs()[2].errorMessage).startsWith("valid announcements dropped from 132"))

        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        assertEquals("applied after a suspicious run: 20 valid", runs()[3].errorMessage)
    }

    @Test
    fun `유효한 공고가 0건이었던 이상치 실행은 기준이 되지 않는다`() {
        fakeSource.next = kStartupBatch("kstartup/announcements-open-all.json")
        ingestion.runAll()
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1)
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUSPICIOUS", "SUSPICIOUS"), runs().map { it.status })
        assertTrue(checkNotNull(runs()[2].errorMessage).startsWith("valid announcements dropped from 132"))
    }

    @Test
    fun `마감된 공고를 계속 주는 출처는 그 공고가 이번에도 있으면 기준에서 빼지 않는다`() {
        val day = LocalDate.parse("2026-12-14")
        val ids = (1..100).map { it.toString() }

        // 1-60 end today; a full-list feed keeps listing them after they end.
        fun drafts(keep: List<String>) =
            keep.map { id -> draft(externalId = id, applyEndDate = if (id.toInt() <= 60) day else day.plusDays(30)) }
        fakeSource.next = SourceBatch(drafts(ids), emptyList(), 1)
        ingestion.runAll()
        // Next day the feed is broken: 30 ended ones still listed and only 4 of the 40 open.
        fakeSource.next = SourceBatch(drafts(ids.take(30) + ids.slice(60..63)), emptyList(), 1)
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals("SUSPICIOUS", runs().last().status)
        assertEquals("valid announcements dropped from 100 (70 after 30 ended) to 34", runs().last().errorMessage)
    }

    @Test
    fun `기준 실행에 없던 저장분은 마감됐어도 기준에서 빼지 않는다`() {
        val day1 = LocalDate.parse("2026-12-15")
        // Day 0: rows that leave the feed afterwards and end on day 1.
        fakeSource.next = SourceBatch((41..100).map { draft(externalId = "$it", applyEndDate = day1) }, emptyList(), 1)
        ingestion.runAll()
        // Day 1 (the baseline): 40 others, still open later.
        clock.advance(Duration.ofDays(1))
        val open = (1..40).map { draft(externalId = "$it", applyEndDate = day1.plusDays(30)) }
        fakeSource.next = SourceBatch(open, emptyList(), 1)
        ingestion.runAll()
        // Day 2: the feed breaks down to 15.
        clock.advance(Duration.ofDays(1))
        fakeSource.next = SourceBatch(open.take(15), emptyList(), 1)
        ingestion.runAll()

        assertEquals("SUSPICIOUS", runs().last().status)
        assertEquals("valid announcements dropped from 40 to 15", runs().last().errorMessage)
    }

    @Test
    fun `공고 저장이 전부 실패하면 성공이 아니라 실패로 기록하고 알린다`() {
        // Not JSON for the jsonb column: every save fails in the database, as a schema fault would.
        val broken = listOf("a", "b").map { draft(externalId = it, rawPayload = "not json") }
        fakeSource.next = SourceBatch(broken, emptyList(), 1)

        ingestion.runAll()

        val run = runs().single()
        assertEquals("FAILED", run.status)
        assertEquals("every announcement failed to save (2); failed external ids: a, b", run.errorMessage)
        assertTrue(
            mailer
                .sentTo("ops@gettruffle.app")
                .single()
                .subject
                .contains("저장 전부 실패"),
        )
    }

    @Test
    fun `해가 바뀌어 접수 기간이 끝난 공고가 한꺼번에 빠져도 급감으로 보지 않는다`() {
        val all = kStartupBatch("kstartup/announcements-open-all.json").drafts
        val newYear = LocalDate.parse("2027-01-01")
        val lastDay = LocalDate.parse("2026-12-31")
        clock.set(Instant.parse("2026-12-30T21:00:00Z"))
        fakeSource.next = SourceBatch(all.filter { (it.applyEndDate ?: LocalDate.MAX) >= lastDay }, emptyList(), 1)
        ingestion.runAll()
        val stillOpen = all.filter { (it.applyEndDate ?: LocalDate.MAX) >= newYear }
        clock.advance(Duration.ofDays(1))
        fakeSource.next = SourceBatch(stillOpen, emptyList(), 1)

        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUCCEEDED"), runs().map { it.status })
        // 56 of the 77 recruiting on 12-31 ended that day; without that allowance 21 of 77 is a drop.
        assertEquals(listOf(77, 21), runs().map { it.counts.fetched })
        assertTrue(mailer.all().isEmpty())
    }

    @Test
    fun `마감 id로 절반 넘게 닫히면 첫 실행은 마감도 막고 다음 실행도 같으면 마감을 반영한다`() {
        val ids = (1..100).map { it.toString() }
        fakeSource.next = SourceBatch(ids.map { draft(externalId = it) }, emptyList(), 1)
        ingestion.runAll()
        fakeSource.next =
            SourceBatch(ids.drop(60).map { draft(externalId = it) }, emptyList(), 1, closedIds = ids.take(60))
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals("SUSPICIOUS", runs().last().status)
        assertEquals(0, count("select count(*) from announcement where closed_on is not null"))

        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals("SUCCEEDED", runs().last().status)
        assertEquals(60, count("select count(*) from announcement where closed_on is not null"))
        val subjects = mailer.sentTo("ops@gettruffle.app").map { it.subject }
        assertTrue(subjects.any { it.contains("이상치 다음 실행 반영함") })
        assertTrue(subjects.any { it.contains("마감 급증") })
    }

    @Test
    fun `증분 출처는 0건이거나 크게 줄어도 의심으로 보지 않고 반영한다`() {
        fakeSource.incremental = true
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1"), draft(externalId = "2")), emptyList(), 1)
        ingestion.runAll()
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1)
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(listOf("SUCCEEDED", "SUCCEEDED"), runs().map { it.status })
        assertEquals(2, count("select count(*) from announcement"))
        assertTrue(mailer.all().isEmpty())
    }

    @Test
    fun `증분 출처가 평일 사흘 연속 원본 0건이면 반영은 하고 하루 한 번만 알린다`() {
        fakeSource.incremental = true
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1, scanned = 0)
        // Wednesday, Thursday and Friday before the default Monday.
        clock.set(DEFAULT_NOW.minus(Duration.ofDays(5)))
        repeat(3) {
            ingestion.runAll()
            clock.advance(Duration.ofDays(1))
        }
        clock.advance(Duration.ofDays(-1))

        assertEquals(listOf("SUCCEEDED", "SUCCEEDED", "SUCCEEDED"), runs().map { it.status })
        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue(alert.subject.contains("원본 0건 지속"))
        assertTrue(alert.text.contains("2026-12-09 to 2026-12-11"))

        ingestion.runAll()
        assertEquals(1, mailer.sentTo("ops@gettruffle.app").size)
    }

    @Test
    fun `증분 출처가 원본을 읽으면 결과가 범위 밖이라 0건이어도 알리지 않는다`() {
        fakeSource.incremental = true
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1, scanned = 12)
        clock.set(DEFAULT_NOW.minus(Duration.ofDays(5)))
        repeat(3) {
            ingestion.runAll()
            clock.advance(Duration.ofDays(1))
        }

        assertEquals(listOf(12, 12, 12), jdbc.queryForList("select scanned from ingestion_run", Int::class.java))
        assertTrue(mailer.all().isEmpty())
    }

    @Test
    fun `출처가 마감으로 알린 공고는 저장분만 마감하고 처음 보는 것은 만들지 않으며 다시 나오면 마감을 푼다`() {
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1"), draft(externalId = "2")), emptyList(), 1)
        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        fakeSource.next = SourceBatch(listOf(draft(externalId = "2")), emptyList(), 1, closedIds = listOf("1", "999"))

        ingestion.runAll()

        assertEquals(2, count("select count(*) from announcement"))
        assertEquals(
            1,
            count("select count(*) from announcement where external_id = '1' and closed_on = date '2026-12-15'"),
        )
        assertEquals(1, count("select count(*) from announcement where external_id = '2' and closed_on is null"))

        assertEquals("closed by source: 1", runs().last().errorMessage)

        clock.advance(Duration.ofDays(1))
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1"), draft(externalId = "2")), emptyList(), 1)
        ingestion.runAll()
        assertEquals(0, count("select count(*) from announcement where closed_on is not null"))
    }

    @Test
    fun `한 번에 모집 중의 5분의 1 넘게 마감되면 반영은 하고 관리자에게 알린다`() {
        val ids = (1..100).map { it.toString() }
        fakeSource.next = SourceBatch(ids.map { draft(externalId = it) }, emptyList(), 1)
        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        fakeSource.next =
            SourceBatch(ids.drop(25).map { draft(externalId = it) }, emptyList(), 1, closedIds = ids.take(25))

        ingestion.runAll()

        assertEquals(25, count("select count(*) from announcement where closed_on is not null"))
        assertEquals("SUCCEEDED", runs().last().status)
        assertEquals("closed by source: 25", runs().last().errorMessage)
        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue(alert.subject.contains("마감 급증"))
        assertTrue(alert.text.contains("closed 25 of 100 open announcements in one run"))
    }

    @Test
    fun `이상치로 아무것도 반영하지 않은 실행은 마감도 반영하지 않는다`() {
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1")), emptyList(), 1)
        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1, closedIds = listOf("1"))

        ingestion.runAll()

        assertEquals("SUSPICIOUS", runs().last().status)
        assertEquals(0, count("select count(*) from announcement where closed_on is not null"))
    }

    @Test
    fun `국고보조금 응답도 두 번 수집해 중복이 없다`() {
        fakeSource.source = Source.SUBSIDY
        fakeSource.incremental = true
        fakeSource.next = subsidyBatch("subsidy/updated-20261007.json", "subsidy/updated-20261118.json")

        ingestion.runAll()
        clock.advance(Duration.ofDays(1))
        ingestion.runAll()

        assertEquals(4, count("select count(*) from announcement where source = 'SUBSIDY'"))
        assertEquals(listOf(Counts(4, 4, 0, 0, 2), Counts(4, 0, 0, 0, 2)), runs().map { it.counts })
    }

    @Test
    fun `한 출처의 실행 기록이나 조용한 고장 확인이 실패해도 뒤 출처는 수집한다`() {
        val failing =
            object : IngestionRuns(runRepository, clock) {
                override fun start(source: Source): IngestionRunResponse =
                    if (source == Source.K_STARTUP) error("database down") else realRuns.start(source)

                override fun succeed(
                    id: UUID,
                    counts: IngestionCounts,
                    apiCalls: Int,
                    note: String?,
                    scanned: Int?,
                ) = realRuns.succeed(id, counts, apiCalls, note, scanned)

                override fun scannedByDay(source: Source): List<DailyScan> = error("scan query failed")
            }

        fun incremental(source: Source) =
            FakeAnnouncementSource().apply {
                this.source = source
                incremental = true
            }
        val bizinfo = incremental(Source.BIZINFO)
        val scholarship = incremental(Source.KOSAF_SCHOLARSHIP)
        val isolated =
            AnnouncementIngestion(
                listOf(fakeSource, bizinfo, scholarship),
                failing,
                upserts,
                adminMail,
                properties,
                SyncTaskExecutor(),
                clock,
            )

        isolated.runAll()

        assertEquals(0, fakeSource.calls.get())
        assertEquals(1, bizinfo.calls.get())
        assertEquals(1, scholarship.calls.get())
        assertEquals(listOf("SUCCEEDED", "SUCCEEDED"), runs().map { it.status })
    }

    @Test
    fun `가져온 공고가 하나도 없으면 의심으로 남기고 알린다`() {
        fakeSource.next = SourceBatch(emptyList(), emptyList(), 1)

        ingestion.runAll()

        assertEquals("SUSPICIOUS", runs().single().status)
        assertEquals(1, mailer.sentTo("ops@gettruffle.app").size)
    }

    @Test
    fun `호출이 실패하면 실패로 기록하고 관리자에게 알린다`() {
        fakeSource.failNext = SourceFetchException("K-Startup gateway error 22 LIMITED_NUMBER", apiCalls = 1)

        ingestion.runAll()

        val run = runs().single()
        assertEquals("FAILED", run.status)
        assertEquals("K-Startup gateway error 22 LIMITED_NUMBER", run.errorMessage)
        assertEquals(1, run.counts.apiCalls)
        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue(alert.subject.contains("수집 실패"))
        assertTrue(alert.text.contains("K-Startup gateway error 22 LIMITED_NUMBER"))
    }

    @Test
    fun `정규화에 실패한 항목은 실패 수와 외부 id 샘플로 남기고 나머지는 반영한다`() {
        fakeSource.next = SourceBatch(listOf(draft(externalId = "1")), listOf("179999", "?"), 1)

        ingestion.runAll()

        val run = runs().single()
        assertEquals("SUCCEEDED", run.status)
        assertEquals(Counts(3, 1, 0, 2, 1), run.counts)
        assertEquals("failed external ids: 179999, ?", run.errorMessage)
        assertEquals(1, count("select count(*) from announcement"))
    }

    @Test
    fun `죽은 프로세스가 남긴 실행 중 기록은 다음 실행이 실패로 닫는다`() {
        jdbc.update(
            """
            insert into ingestion_run (id, source, started_at, status, fetched, created, updated, failed, api_calls, created_at, updated_at)
            values (gen_random_uuid(), 'K_STARTUP', now(), 'RUNNING', 0, 0, 0, 0, 3, now(), now())
            """.trimIndent(),
        )
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)

        ingestion.runAll()

        val statuses = jdbc.queryForList("select status, error_message from ingestion_run order by started_at")
        assertEquals(1, statuses.count { it["status"] == "SUCCEEDED" })
        assertEquals("interrupted before finishing", statuses.single { it["status"] == "FAILED" }["error_message"])
    }

    @Test
    fun `같은 출처가 수집 중이면 새로 시작하지 않는다`() {
        var nested: IngestionStart? = null
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)
        fakeSource.onFetch = { nested = ingestion.start(Source.K_STARTUP) }

        val outer = ingestion.start(Source.K_STARTUP)

        assertTrue(outer is IngestionStart.Started)
        assertEquals(IngestionStart.AlreadyRunning, nested)
        assertEquals(1, fakeSource.calls.get())
    }

    @Test
    fun `키가 없는 출처는 시작할 수 없고 전체 실행에서는 건너뛰며 관리자에게 알린다`() {
        fakeSource.configured = false

        val result = ingestion.start(Source.K_STARTUP)
        ingestion.runAll()

        assertEquals(IngestionStart.Unavailable, result)
        assertEquals(0, fakeSource.calls.get())
        assertNull(jdbc.queryForList("select id from ingestion_run").firstOrNull())
        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue(alert.subject.contains("API 키 없음"))
    }

    private fun count(sql: String): Int = jdbc.queryForObject(sql, Int::class.java) ?: 0

    private fun snapshot(): List<Map<String, Any?>> =
        jdbc.queryForList(
            "select external_id, content_hash, body_text, updated_at, last_seen_at from announcement order by external_id",
        )

    private fun runs(): List<Run> =
        jdbc.query("select * from ingestion_run order by started_at, created_at") { rs, _ ->
            Run(
                status = rs.getString("status"),
                errorMessage = rs.getString("error_message"),
                counts =
                    Counts(
                        rs.getInt("fetched"),
                        rs.getInt("created"),
                        rs.getInt("updated"),
                        rs.getInt("failed"),
                        rs.getInt("api_calls"),
                    ),
            )
        }

    private data class Run(
        val status: String,
        val errorMessage: String?,
        val counts: Counts,
    )

    private data class Counts(
        val fetched: Int,
        val created: Int,
        val updated: Int,
        val failed: Int,
        val apiCalls: Int,
    )
}
