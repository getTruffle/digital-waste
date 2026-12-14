package app.gettruffle.domain.admin.controller

import app.gettruffle.domain.ingestion.client.SourceBatch
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.asAdmin
import app.gettruffle.support.asUser
import app.gettruffle.support.draft
import app.gettruffle.support.xsrf
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import java.util.UUID
import kotlin.test.assertEquals

class AdminIngestionRunApiTest : IntegrationTest() {
    private val adminId = UUID.randomUUID()

    @Test
    fun `관리자가 수집을 시작하면 202로 실행 기록을 받고 이력에 결과가 남는다`() {
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)

        start(asAdmin = true).andExpect {
            status { isAccepted() }
            jsonPath("$.source") { value("k_startup") }
            jsonPath("$.status") { value("running") }
            jsonPath("$.startedAt") { value("2026-12-14T00:00:00Z") }
        }

        mockMvc.get("/api/v1/admin/ingestion-runs") { with(asAdmin(adminId)) }.andExpect {
            status { isOk() }
            jsonPath("$.totalItems") { value(1) }
            jsonPath("$.items[0].status") { value("succeeded") }
            jsonPath("$.items[0].fetched") { value(1) }
            jsonPath("$.items[0].created") { value(1) }
            jsonPath("$.items[0].apiCalls") { value(1) }
        }
    }

    @Test
    fun `수집 이력의 범위 밖 페이지는 400이다`() {
        mockMvc.get("/api/v1/admin/ingestion-runs?page=21474837&size=100") { with(asAdmin(adminId)) }.andExpect {
            status { isBadRequest() }
            jsonPath("$.code") { value("INVALID_INPUT") }
        }
        mockMvc.get("/api/v1/admin/ingestion-runs?page=10001") { with(asAdmin(adminId)) }.andExpect {
            status { isBadRequest() }
        }
        mockMvc.get("/api/v1/admin/ingestion-runs?page=10000&size=100") { with(asAdmin(adminId)) }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `같은 출처가 수집 중이면 409`() {
        var nested: ResultActionsDsl? = null
        fakeSource.next = SourceBatch(listOf(draft()), emptyList(), 1)
        fakeSource.onFetch = { nested = start(asAdmin = true) }

        start(asAdmin = true).andExpect { status { isAccepted() } }

        nested?.andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("INGESTION_ALREADY_RUNNING") }
        } ?: error("nested request was not made")
    }

    @Test
    fun `키가 없는 출처는 409`() {
        fakeSource.configured = false

        start(asAdmin = true).andExpect {
            status { isConflict() }
            jsonPath("$.code") { value("INGESTION_SOURCE_UNAVAILABLE") }
        }
    }

    @Test
    fun `모르는 출처는 400`() {
        mockMvc
            .post("/api/v1/admin/ingestion-runs") {
                with(asAdmin(adminId))
                contentType = MediaType.APPLICATION_JSON
                content = """{"source":"unknown_portal"}"""
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_INPUT") }
            }
    }

    @Test
    fun `관리자가 아니면 403이고 로그인하지 않으면 401`() {
        start(asAdmin = false).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        mockMvc
            .post("/api/v1/admin/ingestion-runs") {
                with(xsrf())
                contentType = MediaType.APPLICATION_JSON
                content = """{"source":"k_startup"}"""
            }.andExpect { status { isUnauthorized() } }
        mockMvc.get("/api/v1/admin/ingestion-runs").andExpect { status { isUnauthorized() } }
        assertNoRunStarted()
    }

    private fun start(asAdmin: Boolean) =
        mockMvc.post("/api/v1/admin/ingestion-runs") {
            with(if (asAdmin) asAdmin(adminId) else asUser(adminId))
            contentType = MediaType.APPLICATION_JSON
            content = """{"source":"k_startup"}"""
        }

    private fun assertNoRunStarted() {
        assertEquals(0, fakeSource.calls.get())
    }
}
