package app.gettruffle.global.security

import app.gettruffle.support.CSRF_COOKIE
import app.gettruffle.support.ProbeController
import app.gettruffle.support.USER_TOKEN
import app.gettruffle.support.WebLayerTestConfig
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.context.TestPropertySource
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@WebMvcTest(controllers = [ProbeController::class])
@ActiveProfiles("test")
@Import(WebLayerTestConfig::class)
@TestPropertySource(
    properties = [
        "app.web.origins=https://gettruffle.app",
        "app.web.client-url=https://gettruffle.app",
        "app.web.csrf-cookie-domain=gettruffle.app",
    ],
)
class CsrfCookieDomainTest(
    @Autowired private val mockMvc: MockMvc,
) {
    @Test
    fun `웹과 API가 다른 호스트면 웹 스크립트가 읽도록 CSRF 쿠키에 상위 도메인을 단다`() {
        val response =
            mockMvc
                .get("/api/v1/probe/csrf") { cookie(Cookie(SessionCookies.NAME, USER_TOKEN)) }
                .andExpect { status { isOk() } }
                .andReturn()
                .response

        assertEquals("gettruffle.app", response.getCookie(CSRF_COOKIE)?.domain)
        // The session cookie stays on the API host.
        assertTrue(
            response.getHeaders(HttpHeaders.SET_COOKIE).none {
                it.contains("Domain=") &&
                    !it.startsWith(CSRF_COOKIE)
            },
        )
    }
}
