package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.ProfileRun
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.domain.announcement.service.AnnouncementUpserts
import app.gettruffle.domain.ingestion.client.SubsidyNormalizer
import app.gettruffle.domain.ingestion.client.SubsidyResponse
import app.gettruffle.global.error.ErrorAlerts
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import app.gettruffle.support.gov24Batch
import app.gettruffle.support.kStartupBatch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ProfileRefreshTest : IntegrationTest() {
    @Autowired
    private lateinit var refresh: ProfileRefresh

    @Autowired
    private lateinit var upserts: AnnouncementUpserts

    @Autowired
    private lateinit var profiles: AnnouncementProfiles

    @Autowired
    private lateinit var rules: RuleProfileBuilder

    @Autowired
    private lateinit var errorAlerts: ErrorAlerts

    // A type no other test reports, so the hourly alert throttle shared across tests never hides it.
    private class MappingBroke : RuntimeException()

    @Test
    fun `공통 서식본이 없는 공고를 원본에서 만들고 다시 돌리면 만들 것이 없다`() {
        val drafts = kStartupBatch("kstartup/announcements-open-all.json").drafts.take(5) + gov24Batch().drafts.take(5)
        drafts.forEach { upserts.upsert(it) }

        assertEquals(ProfileRun(built = 10, failed = 0), refresh.runOnce())
        assertEquals(ProfileRun(built = 0, failed = 0), refresh.runOnce())

        assertEquals(10, count("select count(*) from announcement_profile"))
        assertEquals(
            0,
            count(
                """
                select count(*) from announcement a join announcement_profile p on p.announcement_id = a.id
                where p.content_hash <> a.content_hash or p.profile_version <> ${SourceProfiles.VERSION}
                """,
            ),
        )
    }

    @Test
    fun `원본 내용이 바뀐 공고만 다시 만든다`() {
        val drafts = kStartupBatch("kstartup/announcements-open-all.json").drafts.take(3)
        drafts.forEach { upserts.upsert(it) }
        refresh.runOnce()

        upserts.upsert(drafts.first().copy(bodyText = drafts.first().bodyText + "\n\n[우대 사항]\n청년 우대"))

        assertEquals(ProfileRun(built = 1, failed = 0), refresh.runOnce())
        val sections =
            jdbc.queryForObject(
                """
                select p.document -> 'sections' from announcement_profile p join announcement a on a.id = p.announcement_id
                where a.external_id = ?
                """.trimIndent(),
                String::class.java,
                drafts.first().externalId,
            )
        assertEquals(true, sections?.contains("청년 우대"))
    }

    @Test
    fun `만들지 못한 공고는 건너뛰고 다음 묶음까지 만들며 실패는 다음 실행에 다시 시도하고 한 번만 알린다`() {
        val ids = (1..5).map { createAnnouncement(firstSeenAt = clock.instant().minus(Duration.ofMinutes(10L - it))) }
        // The two earliest fill the first batch, which used to stop the run with nothing built.
        val broken = ids.take(2).toSet()
        val builder = ProfileBuilder { input -> if (input.id in broken) throw MappingBroke() else rules.build(input) }
        val small = AnalysisProperties(AnalysisProperties.Profile(batchSize = 2, maxBatches = 10))
        val skipping = ProfileRefresh(profiles, small, builder, errorAlerts)

        assertEquals(ProfileRun(built = 3, failed = 2), skipping.runOnce())
        assertEquals(3, count("select count(*) from announcement_profile"))
        clock.advance(Duration.ofMinutes(5))
        assertEquals(ProfileRun(built = 0, failed = 2), skipping.runOnce())

        val alert = mailer.sentTo("ops@gettruffle.app").single()
        assertTrue("MappingBroke" in alert.subject)
        assertTrue("공통 서식본 생성 (2건 실패)" in alert.text)
    }

    @Test
    fun `수행기관 이름이 빈 행이 섞인 국고보조금은 수집부터 저장을 거쳐도 지역 필터 키가 비어 있다`() {
        val rows = SubsidyResponse.parse(TEST_JSON, 200, fixture("subsidy/updated-20261118.json")).items
        val id =
            rows.firstNotNullOf { row ->
                SubsidyResponse.announcementId(row)?.takeIf {
                    "함안군" in
                        row.path("DLVPL_NM").asString("")
                }
            }
        val haman = rows.filter { SubsidyResponse.announcementId(it) == id }
        val unnamed =
            haman
                .first()
                .deepCopy()
                .put("DDTLBZ_ID", "blank-agency")
                .put("DLVPL_NM", "")
        val draft = SubsidyNormalizer.normalize(haman + listOf(unnamed), TEST_JSON)
        upserts.upsert(draft)

        refresh.runOnce()

        val row =
            jdbc.queryForMap(
                """
                select cardinality(p.regions) as regions, jsonb_array_length(p.document -> 'places') as places,
                       a.organization
                from announcement_profile p join announcement a on a.id = p.announcement_id
                where a.external_id = ?
                """.trimIndent(),
                draft.externalId,
            )
        assertEquals(0, row["regions"])
        assertEquals(0, row["places"])
        assertEquals("농촌진흥청", row["organization"])
    }

    @Test
    fun `공개 목록과 상세에 공통 서식이 실리고 아직 없으면 비어 있다`() {
        val draft = kStartupBatch("kstartup/announcements-open-all.json").drafts.single { it.externalId == "179986" }
        upserts.upsert(draft)
        refresh.runOnce()
        val id = idOf("179986")
        val pending = createAnnouncement(externalId = "pending-1")

        mockMvc.get("/api/v1/announcements").andExpect {
            status { isOk() }
            jsonPath("$.items[?(@.id == '$id')].profile.kind") { value("support_program") }
            jsonPath("$.items[?(@.id == '$id')].profile.applicantType") { value("both") }
            jsonPath("$.items[?(@.id == '$id')].profile.interestFields[0]") { value("facility_incubation") }
            jsonPath("$.items[?(@.id == '$id')].profile.places[0].region") { value("nationwide") }
            jsonPath("$.items[?(@.id == '$id')].profile.places[0].basis") { value("coverage") }
            jsonPath("$.items[?(@.id == '$id')].profile.periodType") { value("dated") }
            jsonPath("$.items[?(@.id == '$id')].profile.linkKind") { value("announcement") }
            jsonPath("$.items[?(@.id == '$pending')].profile") { value(null) }
        }
        mockMvc.get("/api/v1/announcements/$id").andExpect {
            status { isOk() }
            jsonPath("$.profile.kind") { value("support_program") }
            jsonPath("$.profile.loan") { value(false) }
            jsonPath("$.profile.sections") { doesNotExist() }
            jsonPath("$.profile.conditions") { doesNotExist() }
        }
        mockMvc.get("/api/v1/announcements/$pending").andExpect {
            status { isOk() }
            jsonPath("$.profile") { value(null) }
        }
    }

    private fun idOf(externalId: String): UUID =
        checkNotNull(
            jdbc.queryForObject("select id from announcement where external_id = ?", UUID::class.java, externalId),
        )

    private fun count(sql: String) = checkNotNull(jdbc.queryForObject(sql.trimIndent(), Int::class.java))
}
