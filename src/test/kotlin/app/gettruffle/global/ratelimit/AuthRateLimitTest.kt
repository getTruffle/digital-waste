package app.gettruffle.global.ratelimit

import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.xsrf
import org.junit.jupiter.api.Test
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.request.RequestPostProcessor
import java.net.URI
import java.time.Duration
import java.util.UUID

class AuthRateLimitTest : IntegrationTest() {
    @Test
    fun `한 주소는 10분에 20번까지 로그인 흐름 요청을 보낸다`() {
        repeat(20) { request(FIRST).andExpect { status { isAccepted() } } }

        request(FIRST).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("TOO_MANY_REQUESTS") }
            header { string(HttpHeaders.RETRY_AFTER, "600") }
        }
        request(SECOND).andExpect { status { isAccepted() } }

        clock.advance(Duration.ofMinutes(10))
        request(FIRST).andExpect { status { isAccepted() } }
    }

    @Test
    fun `퍼센트 인코딩한 경로도 같은 로그인 흐름으로 센다`() {
        repeat(20) { request(FIRST).andExpect { status { isAccepted() } } }

        listOf("/api/v1/%61uth/magic-links", "/api/v1/auth/magic%2Dlinks").forEach { path ->
            mockMvc
                .post(URI.create(path)) {
                    with(from(FIRST))
                    with(xsrf())
                    contentType = MediaType.APPLICATION_JSON
                    content = """{"email":"probe-${UUID.randomUUID()}@example.com"}"""
                }.andExpect { status { isTooManyRequests() } }
        }
    }

    @Test
    fun `로그인 흐름이 아닌 요청은 세지 않는다`() {
        repeat(25) {
            mockMvc.post("/api/v1/me/bookmarks/0193e000-0000-7000-8000-000000000000") {
                with(from(FIRST))
                with(xsrf())
            }
        }

        request(FIRST).andExpect { status { isAccepted() } }
    }

    // A fresh address per request, so the per-address link wait never answers before the filter does.
    private fun request(address: String) =
        mockMvc.post("/api/v1/auth/magic-links") {
            with(from(address))
            with(xsrf())
            contentType = MediaType.APPLICATION_JSON
            content = """{"email":"probe-${UUID.randomUUID()}@example.com"}"""
        }

    private fun from(address: String) =
        RequestPostProcessor {
            it.remoteAddr = address
            it
        }

    private companion object {
        const val FIRST = "203.0.113.7"
        const val SECOND = "203.0.113.8"
    }
}
