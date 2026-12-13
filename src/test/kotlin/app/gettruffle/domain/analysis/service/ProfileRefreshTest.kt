package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.service.AnnouncementUpserts
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.gov24Batch
import app.gettruffle.support.kStartupBatch
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.util.UUID
import kotlin.test.assertEquals

class ProfileRefreshTest : IntegrationTest() {
    @Autowired
    private lateinit var refresh: ProfileRefresh

    @Autowired
    private lateinit var upserts: AnnouncementUpserts

    @Test
    fun `공통 서식본이 없는 공고를 원본에서 만들고 다시 돌리면 만들 것이 없다`() {
        val drafts = kStartupBatch("kstartup/announcements-open-all.json").drafts.take(5) + gov24Batch().drafts.take(5)
        drafts.forEach { upserts.upsert(it) }

        assertEquals(10, refresh.runOnce())
        assertEquals(0, refresh.runOnce())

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

        assertEquals(1, refresh.runOnce())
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
