package app.gettruffle.domain.announcement.controller

import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.support.IntegrationTest
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.test.web.servlet.get
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

class AnnouncementApiTest : IntegrationTest() {
    @Test
    fun `공개 목록은 로그인 없이 출처 표기와 고지를 담아 돌려준다`() {
        val id = createAnnouncement(externalId = "179986")

        mockMvc.get("/api/v1/announcements").andExpect {
            status { isOk() }
            header { string(HttpHeaders.CACHE_CONTROL, "max-age=300, public") }
            jsonPath("$.items[0].id") { value(id.toString()) }
            jsonPath("$.items[0].source") { value("k_startup") }
            jsonPath("$.items[0].status") { value("open") }
            jsonPath("$.items[0].attribution.sourceName") { value("창업진흥원 K-Startup") }
            jsonPath("$.items[0].attribution.licenseNotice") { isNotEmpty() }
            jsonPath("$.items[0].attribution.originalUrl") {
                value("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179986")
            }
            jsonPath("$.items[0].notices.unofficial") { value(LegalNotices.UNOFFICIAL) }
            jsonPath("$.items[0].notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
            jsonPath("$.page") { value(0) }
            jsonPath("$.size") { value(20) }
            jsonPath("$.totalItems") { value(1) }
        }
    }

    @Test
    fun `모집 상태는 서울 날짜로 계산하고 마감일 당일까지 모집 중이다`() {
        val endsToday = createAnnouncement(title = "오늘 마감", applyEndDate = TODAY)
        val endedYesterday = createAnnouncement(title = "어제 마감", applyEndDate = TODAY.minusDays(1))
        val startsTomorrow =
            createAnnouncement(title = "내일 시작", applyStartDate = TODAY.plusDays(1), applyEndDate = TODAY.plusDays(9))
        val rolling = createAnnouncement(title = "상시", applyEndDate = null, rolling = true)

        mockMvc.get("/api/v1/announcements?status=open").andExpect {
            status { isOk() }
            jsonPath("$.items[*].id") { value(contains(endsToday.toString(), rolling.toString())) }
        }
        mockMvc.get("/api/v1/announcements?status=closed").andExpect {
            jsonPath("$.items[*].id") { value(contains(endedYesterday.toString())) }
            jsonPath("$.items[0].status") { value("closed") }
        }
        mockMvc.get("/api/v1/announcements?status=upcoming").andExpect {
            jsonPath("$.items[*].id") { value(contains(startsTomorrow.toString())) }
            jsonPath("$.items[0].status") { value("upcoming") }
        }
    }

    @Test
    fun `출처가 마감으로 알린 상시 공고는 날짜와 관계없이 마감이고 모집 중·예정 목록에서 빠진다`() {
        val closedRolling = createAnnouncement(title = "상시였다 마감", applyEndDate = null, rolling = true)
        val closedEarly =
            createAnnouncement(title = "일찍 마감", applyStartDate = TODAY.plusDays(1), applyEndDate = TODAY.plusDays(9))
        val open = createAnnouncement(title = "상시", applyEndDate = null, rolling = true)
        jdbc.update("update announcement set closed_on = ? where id in (?, ?)", TODAY, closedRolling, closedEarly)

        mockMvc.get("/api/v1/announcements?status=open").andExpect {
            jsonPath("$.items[*].id") { value(contains(open.toString())) }
        }
        mockMvc.get("/api/v1/announcements?status=upcoming").andExpect {
            jsonPath("$.totalItems") { value(0) }
        }
        mockMvc.get("/api/v1/announcements?status=closed").andExpect {
            jsonPath("$.items[*].status") { value(contains("closed", "closed")) }
            jsonPath("$.totalItems") { value(2) }
        }
        mockMvc.get("/api/v1/announcements/$closedRolling").andExpect {
            jsonPath("$.status") { value("closed") }
            jsonPath("$.applyEndDate") { value(null as Any?) }
        }
    }

    @Test
    fun `서울 자정이 지나면 마감일이 어제가 된 공고는 마감으로 바뀐다`() {
        val id = createAnnouncement(applyEndDate = TODAY)
        clock.advance(Duration.ofHours(15))

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("closed") }
        }
    }

    @Test
    fun `전체 목록은 먼저 수집한 공고가 뒤에 온다`() {
        val older = createAnnouncement(firstSeenAt = clock.instant().minus(Duration.ofDays(1)))
        val newer = createAnnouncement()

        mockMvc.get("/api/v1/announcements").andExpect {
            jsonPath("$.items[*].id") { value(contains(newer.toString(), older.toString())) }
        }
    }

    @Test
    fun `모르는 모집 상태나 범위를 벗어난 페이지 크기는 400`() {
        mockMvc.get("/api/v1/announcements?status=ongoing").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/announcements?size=101").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/announcements?page=-1").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/announcements?page=21474837&size=100").andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/announcements?page=10001").andExpect {
            status { isBadRequest() }
            jsonPath("$.errors[0].field") { value("page") }
        }
        mockMvc.get("/api/v1/announcements?page=10000&size=100").andExpect { status { isOk() } }
    }

    @Test
    fun `상세는 출처 표기와 고지를 담는다`() {
        val id = createAnnouncement(externalId = "179985")

        mockMvc.get("/api/v1/announcements/$id").andExpect {
            status { isOk() }
            header { string(HttpHeaders.CACHE_CONTROL, "max-age=300, public") }
            jsonPath("$.title") { value("2027년 예비창업패키지 예비창업자 모집") }
            jsonPath("$.applyStartDate") { value("2026-12-01") }
            jsonPath("$.applyEndDate") { value("2026-12-31") }
            jsonPath("$.rolling") { value(false) }
            jsonPath("$.updatedAt") { value("2026-12-14T00:00:00Z") }
            jsonPath("$.attribution.originalUrl") {
                value("https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=179985")
            }
            jsonPath("$.notices.unofficial") { value(LegalNotices.UNOFFICIAL) }
            jsonPath("$.notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
        }
    }

    @Test
    fun `없는 공고는 404`() {
        mockMvc.get("/api/v1/announcements/${UUID.randomUUID()}").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("ANNOUNCEMENT_NOT_FOUND") }
        }
    }

    @Test
    fun `사이트맵은 공고 id와 수정 시각을 준다`() {
        val id = createAnnouncement()

        mockMvc.get("/api/v1/announcements/sitemap").andExpect {
            status { isOk() }
            jsonPath("$[0].id") { value(id.toString()) }
            jsonPath("$[0].updatedAt") { value("2026-12-14T00:00:00Z") }
        }
    }

    private companion object {
        // DEFAULT_NOW is 2026-12-14T00:00Z, which is 09:00 on the 14th in Seoul.
        val TODAY: LocalDate = LocalDate.parse("2026-12-14")
    }
}
