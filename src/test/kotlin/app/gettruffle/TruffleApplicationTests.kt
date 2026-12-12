package app.gettruffle

import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get

class TruffleApplicationTests : IntegrationTest() {
    @Test
    fun `헬스 체크는 인증 없이 UP을 반환한다`() {
        mockMvc.get("/actuator/health").andExpect {
            status { isOk() }
            jsonPath("$.status") { value("UP") }
        }
    }

    @Test
    fun `사용자 경로와 관리자 경로는 세션 없이 401을 반환한다`() {
        listOf("/api/v1/me", "/api/v1/me/feed", "/api/v1/admin/status").forEach { path ->
            mockMvc.get(path).andExpect {
                status { isUnauthorized() }
                jsonPath("$.code") { value("UNAUTHORIZED") }
            }
        }
    }

    @Test
    fun `공개 공고 경로는 로그인 없이 보안을 통과한다`() {
        mockMvc.get("/api/v1/announcements").andExpect {
            status { isNotFound() }
            jsonPath("$.code") { value("RESOURCE_NOT_FOUND") }
        }
    }

    @Test
    fun `test 프로필에서는 OpenAPI 명세를 제공한다`() {
        mockMvc.get("/v3/api-docs").andExpect {
            status { isOk() }
        }
    }
}
