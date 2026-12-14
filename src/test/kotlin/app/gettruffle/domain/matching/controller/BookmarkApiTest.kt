package app.gettruffle.domain.matching.controller

import app.gettruffle.domain.user.service.Bookmarks
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.support.DEFAULT_NOW
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.asUser
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.put
import java.time.Duration
import java.util.UUID
import kotlin.test.assertEquals

class BookmarkApiTest : IntegrationTest() {
    @Test
    fun `로그인하지 않으면 북마크는 401이다`() {
        mockMvc.get("/api/v1/me/bookmarks").andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `범위 밖 페이지는 400이다`() {
        val userId = createUser()

        mockMvc.get("/api/v1/me/bookmarks?page=21474837&size=100") { with(asUser(userId)) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/me/bookmarks?page=10001") { with(asUser(userId)) }.andExpect { status { isBadRequest() } }
        mockMvc.get("/api/v1/me/bookmarks?page=10000&size=100") { with(asUser(userId)) }.andExpect { status { isOk() } }
    }

    @Test
    fun `공고를 저장하면 204이고 다시 저장해도 하나이며 목록은 최근 저장순으로 공고 요약과 함께 준다`() {
        val userId = createUser()
        val first = createAnnouncement(title = "먼저 저장")
        val second = createAnnouncement(title = "나중에 저장")

        save(userId, first).andExpect { status { isNoContent() } }
        save(userId, first).andExpect { status { isNoContent() } }
        clock.advance(Duration.ofMinutes(1))
        save(userId, second).andExpect { status { isNoContent() } }

        assertEquals(2, rows("bookmark"))
        mockMvc.get("/api/v1/me/bookmarks") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.items[*].announcement.title") { value(contains("나중에 저장", "먼저 저장")) }
            jsonPath("$.items[1].savedAt") { value("2026-12-14T00:00:00Z") }
            jsonPath("$.items[0].announcement.attribution.sourceName") { exists() }
            jsonPath("$.items[0].announcement.notices.aiDisclaimer") { value(LegalNotices.AI_DISCLAIMER) }
            jsonPath("$.totalItems") { value(2) }
        }
    }

    @Test
    fun `없는 공고는 저장할 수 없다`() {
        save(createUser(), UUID.randomUUID()).andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("ANNOUNCEMENT_NOT_FOUND") }
        }
        assertEquals(0, rows("bookmark"))
    }

    @Test
    fun `저장하지 않은 공고나 다른 회원의 북마크를 지우면 404이고 그 회원의 북마크는 그대로다`() {
        val owner = createUser()
        val other = createUser()
        val announcementId = createAnnouncement()
        createBookmark(owner, announcementId)

        mockMvc.delete("/api/v1/me/bookmarks/$announcementId") { with(asUser(other)) }.andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("BOOKMARK_NOT_FOUND") }
        }
        assertEquals(1, rows("bookmark"))
        mockMvc.get("/api/v1/me/bookmarks") { with(asUser(other)) }.andExpect {
            jsonPath("$.totalItems") { value(0) }
        }

        mockMvc
            .delete(
                "/api/v1/me/bookmarks/$announcementId",
            ) { with(asUser(owner)) }
            .andExpect { status { isNoContent() } }
        assertEquals(0, rows("bookmark"))
    }

    @Test
    fun `북마크는 회원당 200개까지이고 이미 저장한 공고는 다시 저장해도 된다`() {
        val userId = createUser()
        val saved =
            (1..Bookmarks.LIMIT).map {
                createAnnouncement().also { id ->
                    createBookmark(userId, id, DEFAULT_NOW)
                }
            }

        save(userId, createAnnouncement()).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("BOOKMARK_LIMIT_REACHED") }
        }
        save(userId, saved.first()).andExpect { status { isNoContent() } }
        assertEquals(Bookmarks.LIMIT, rows("bookmark"))
    }

    private fun save(
        userId: UUID,
        announcementId: UUID,
    ) = mockMvc.put("/api/v1/me/bookmarks/$announcementId") { with(asUser(userId)) }
}
