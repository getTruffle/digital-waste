package app.gettruffle.domain.announcement.controller

import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.LinkKind
import app.gettruffle.domain.announcement.dto.PeriodType
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.PlaceBasis
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.service.AnnouncementProfiles
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.support.IntegrationTest
import org.hamcrest.Matchers.containsInAnyOrder
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.test.web.servlet.get
import java.time.LocalDate
import java.util.UUID

class AnnouncementFilterApiTest : IntegrationTest() {
    @Autowired
    private lateinit var profiles: AnnouncementProfiles

    @Test
    fun `공고 종류는 여러 값 중 하나만 맞으면 나오고 공통 서식본이 없는 공고는 빠진다`() {
        val program = announcementWith(AnnouncementKind.SUPPORT_PROGRAM)
        val scholarship = announcementWith(AnnouncementKind.SCHOLARSHIP)
        announcementWith(AnnouncementKind.EVENT)
        createAnnouncement(title = "아직 정리 전")

        mockMvc.get("/api/v1/announcements?kind=scholarship").andExpect {
            status { isOk() }
            jsonPath("$.items[*].id") { value(containsInAnyOrder(scholarship.toString())) }
            jsonPath("$.totalItems") { value(1) }
        }
        mockMvc.get("/api/v1/announcements?kind=scholarship&kind=support_program").andExpect {
            jsonPath("$.items[*].id") { value(containsInAnyOrder(scholarship.toString(), program.toString())) }
        }
    }

    @Test
    fun `관심 분야는 하나라도 겹치면 나온다`() {
        val loan = announcementWith(fields = listOf("commercialization", "loan"))
        val scholarship = announcementWith(fields = listOf("scholarship"))
        announcementWith(fields = listOf("market"))
        announcementWith(fields = emptyList())

        mockMvc.get("/api/v1/announcements?interestField=loan&interestField=scholarship").andExpect {
            status { isOk() }
            jsonPath("$.items[*].id") { value(containsInAnyOrder(loan.toString(), scholarship.toString())) }
        }
    }

    @Test
    fun `지역은 그 지역과 전국, 지역 표기가 없는 공고를 함께 보여 준다`() {
        val seoul = announcementWith(regions = listOf("seoul", "gyeonggi"))
        val nationwide = announcementWith(regions = listOf(Place.NATIONWIDE))
        val unknown = announcementWith(regions = emptyList())
        announcementWith(regions = listOf("busan"))
        createAnnouncement(title = "아직 정리 전")

        mockMvc.get("/api/v1/announcements?region=seoul").andExpect {
            status { isOk() }
            jsonPath("$.items[*].id") {
                value(containsInAnyOrder(seoul.toString(), nationwide.toString(), unknown.toString()))
            }
        }
    }

    @Test
    fun `행사 개최지는 보여 주기만 하고 지역 필터로 거르지 않는다`() {
        val heldInBusan = announcementWith(AnnouncementKind.EVENT, venues = listOf("busan"))

        mockMvc.get("/api/v1/announcements?region=seoul").andExpect {
            status { isOk() }
            jsonPath("$.items[*].id") { value(containsInAnyOrder(heldInBusan.toString())) }
            jsonPath("$.items[0].profile.places[0].region") { value("busan") }
            jsonPath("$.items[0].profile.places[0].basis") { value("venue") }
        }
    }

    @Test
    fun `필터끼리는 모두 맞아야 하고 모집 상태와 함께 쓸 수 있다`() {
        val match =
            announcementWith(AnnouncementKind.SUPPORT_PROGRAM, listOf("loan"), listOf("jeonnam_gwangju"))
        announcementWith(AnnouncementKind.EVENT, listOf("loan"), listOf("jeonnam_gwangju"))
        announcementWith(AnnouncementKind.SUPPORT_PROGRAM, listOf("market"), listOf("jeonnam_gwangju"))
        announcementWith(AnnouncementKind.SUPPORT_PROGRAM, listOf("loan"), listOf("busan"))
        announcementWith(
            AnnouncementKind.SUPPORT_PROGRAM,
            listOf("loan"),
            listOf("jeonnam_gwangju"),
            applyEndDate = TODAY.minusDays(1),
        )

        mockMvc
            .get("/api/v1/announcements?status=open&kind=support_program&interestField=loan&region=jeonnam_gwangju")
            .andExpect {
                status { isOk() }
                jsonPath("$.items[*].id") { value(containsInAnyOrder(match.toString())) }
                jsonPath("$.items[0].profile.loan") { value(false) }
                jsonPath("$.items[0].attribution.sourceName") { value("창업진흥원 K-Startup") }
                jsonPath("$.items[0].notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
            }
    }

    @Test
    fun `모르는 종류·관심 분야·지역이나 너무 많은 값은 400`() {
        listOf(
            "kind=contest",
            "interestField=startup",
            "region=gwangju",
            "region=${Place.NATIONWIDE}",
            "region=" + "a".repeat(31),
            (1..21).joinToString("&") { "interestField=loan" },
        ).forEach { query ->
            mockMvc.get("/api/v1/announcements?$query").andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_INPUT") }
            }
        }
    }

    private fun announcementWith(
        kind: AnnouncementKind = AnnouncementKind.SUPPORT_PROGRAM,
        fields: List<String> = emptyList(),
        regions: List<String> = emptyList(),
        applyEndDate: LocalDate? = LocalDate.parse("2026-12-31"),
        venues: List<String> = emptyList(),
    ): UUID {
        val id = createAnnouncement(applyEndDate = applyEndDate)
        val input =
            ProfileInput(
                id,
                Source.K_STARTUP,
                "공고",
                null,
                null,
                null,
                applyEndDate,
                false,
                "",
                emptyMap(),
                "0".repeat(64),
            )
        val draft =
            ProfileDraft(
                kind = kind,
                applicantType = ApplicantType.UNKNOWN,
                periodType = PeriodType.DATED,
                linkKind = LinkKind.ANNOUNCEMENT,
                loan = false,
                interestFields = fields,
                places = regions.map { Place(it, PlaceBasis.COVERAGE) } + venues.map { Place(it, PlaceBasis.VENUE) },
                regions = regions,
                conditions = emptyMap(),
                sections = emptyList(),
            )
        profiles.save(input, PROFILE_VERSION, draft)
        return id
    }

    private companion object {
        val TODAY: LocalDate = LocalDate.parse("2026-12-14")
        const val PROFILE_VERSION = 1
    }
}
