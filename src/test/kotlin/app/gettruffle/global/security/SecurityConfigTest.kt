package app.gettruffle.global.security

import app.gettruffle.support.ADMIN_TOKEN
import app.gettruffle.support.CSRF_COOKIE
import app.gettruffle.support.ProbeController
import app.gettruffle.support.USER_TOKEN
import app.gettruffle.support.WebLayerTestConfig
import app.gettruffle.support.xsrf
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.containsStringIgnoringCase
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.options
import org.springframework.test.web.servlet.post
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@WebMvcTest(controllers = [ProbeController::class])
@ActiveProfiles("test")
@Import(WebLayerTestConfig::class)
class SecurityConfigTest(
    @Autowired private val mockMvc: MockMvc,
) {
    private val userCookie = Cookie(SessionCookies.NAME, USER_TOKEN)
    private val adminCookie = Cookie(SessionCookies.NAME, ADMIN_TOKEN)

    @Test
    fun `API는 세션 쿠키가 없으면 Problem Details 401을 반환한다`() {
        val response =
            mockMvc
                .get("/api/v1/probe")
                .andExpect {
                    status { isUnauthorized() }
                    content { contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON) }
                    jsonPath("$.code") { value("UNAUTHORIZED") }
                }.andReturn()
                .response

        assertTrue(response.getHeaders(HttpHeaders.SET_COOKIE).none { it.startsWith("${SessionCookies.NAME}=") })
    }

    @Test
    fun `세션 쿠키로 API를 호출할 수 있다`() {
        mockMvc.get("/api/v1/probe") { cookie(userCookie) }.andExpect {
            status { isOk() }
        }
    }

    @Test
    fun `알 수 없는 세션 쿠키는 401과 함께 쿠키를 지운다`() {
        val response =
            mockMvc
                .get("/api/v1/probe") { cookie(Cookie(SessionCookies.NAME, "ts_unknown")) }
                .andExpect { status { isUnauthorized() } }
                .andReturn()
                .response

        val cleared = response.getHeaders(HttpHeaders.SET_COOKIE).single { it.startsWith("${SessionCookies.NAME}=") }
        assertTrue(cleared.startsWith("${SessionCookies.NAME}=; Path=/; Max-Age=0"))
        assertTrue("HttpOnly" in cleared && "SameSite=Lax" in cleared)
    }

    @Test
    fun `Authorization 헤더는 인증 수단이 아니다`() {
        mockMvc.get("/api/v1/probe") { header(HttpHeaders.AUTHORIZATION, "Bearer $USER_TOKEN") }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `CSRF 쿠키는 설정의 Secure와 SameSite를 따르고 도메인 설정이 없으면 API 호스트 전용이다`() {
        val cookie =
            checkNotNull(
                mockMvc
                    .get("/api/v1/probe/csrf") { cookie(userCookie) }
                    .andExpect { status { isOk() } }
                    .andReturn()
                    .response
                    .getCookie(CSRF_COOKIE),
            )

        assertTrue(cookie.secure)
        assertEquals("Lax", cookie.getAttribute("SameSite"))
        assertNull(cookie.domain)
        assertFalse(cookie.isHttpOnly)
    }

    @Test
    fun `쓰기 요청은 CSRF 토큰이 없으면 403 CSRF_TOKEN_INVALID를 반환한다`() {
        mockMvc
            .post("/api/v1/probe") {
                cookie(userCookie)
                contentType = MediaType.APPLICATION_JSON
                content = """{"title":"a"}"""
            }.andExpect {
                status { isForbidden() }
                jsonPath("$.code") { value("CSRF_TOKEN_INVALID") }
            }
    }

    @Test
    fun `XSRF-TOKEN 쿠키와 같은 값을 헤더로 보내면 쓰기 요청이 통과한다`() {
        mockMvc
            .post("/api/v1/probe") {
                cookie(userCookie, Cookie(CSRF_COOKIE, "same-value"))
                header(SecurityConfig.CSRF_HEADER, "same-value")
                contentType = MediaType.APPLICATION_JSON
                content = """{"title":"a"}"""
            }.andExpect {
                status { isOk() }
            }
    }

    @Test
    fun `헤더 값이 XSRF-TOKEN 쿠키와 다르면 거부한다`() {
        mockMvc
            .post("/api/v1/probe") {
                cookie(userCookie, Cookie(CSRF_COOKIE, "cookie-value"))
                header(SecurityConfig.CSRF_HEADER, "other-value")
                contentType = MediaType.APPLICATION_JSON
                content = """{"title":"a"}"""
            }.andExpect {
                status { isForbidden() }
                jsonPath("$.code") { value("CSRF_TOKEN_INVALID") }
            }
    }

    @Test
    fun `로그인 경로는 세션 없이 들어오지만 CSRF 토큰은 필요하다`() {
        SIGN_IN_FLOWS.forEach { path ->
            mockMvc.post(path) { with(xsrf()) }.andExpect {
                status { isNotFound() }
            }
            mockMvc.post(path).andExpect {
                status { isForbidden() }
                jsonPath("$.code") { value("CSRF_TOKEN_INVALID") }
            }
        }
    }

    @Test
    fun `로그인 경로라도 POST 이외의 메서드는 거부한다`() {
        mockMvc.get("/api/v1/auth/sign-in").andExpect {
            status { isUnauthorized() }
        }
        mockMvc.get("/api/v1/auth/sign-in") { cookie(userCookie) }.andExpect {
            status { isForbidden() }
        }
    }

    @Test
    fun `수신 거부만 CSRF 토큰 없이 POST할 수 있다`() {
        mockMvc.post("/api/v1/mail/unsubscribe?token=signed").andExpect {
            status { isNotFound() }
        }
        mockMvc.post("/api/v1/mail/other").andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("CSRF_TOKEN_INVALID") }
        }
        mockMvc.get("/api/v1/mail/unsubscribe?token=signed").andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `CSRF 발급, 공개 공고, 메일 열람·클릭 추적은 세션 없이 들어온다`() {
        listOf(
            "/api/v1/auth/csrf",
            "/api/v1/announcements",
            "/api/v1/announcements/0193e000-0000-7000-8000-000000000000",
            "/api/v1/mail/opens/signed",
            "/api/v1/mail/clicks/signed",
        ).forEach { path ->
            mockMvc.get(path).andExpect {
                status { isNotFound() }
            }
        }
    }

    @Test
    fun `공개 공고 경로라도 쓰기는 로그인이 필요하다`() {
        mockMvc.post("/api/v1/announcements") { with(xsrf()) }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `관리자 경로는 관리자만 들어온다`() {
        mockMvc.get("/api/v1/admin/status") { cookie(userCookie) }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("FORBIDDEN") }
        }
        mockMvc.get("/api/v1/admin/status") { cookie(adminCookie) }.andExpect {
            status { isNotFound() }
        }
    }

    @Test
    fun `로그아웃은 세션이 필요하다`() {
        mockMvc.post("/api/v1/auth/sign-out") { with(xsrf()) }.andExpect {
            status { isUnauthorized() }
        }
    }

    @Test
    fun `api 밖의 정해지지 않은 경로는 세션이 있어도 거부한다`() {
        mockMvc.get("/internal/other") { cookie(userCookie) }.andExpect {
            status { isForbidden() }
        }
    }

    @Test
    fun `웹 출처의 CORS preflight는 쿠키와 CSRF 헤더를 허용한다`() {
        mockMvc
            .options("/api/v1/probe") {
                header(HttpHeaders.ORIGIN, WEB_ORIGIN)
                header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type,x-xsrf-token")
            }.andExpect {
                status { isOk() }
                header { string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, WEB_ORIGIN) }
                header { string(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS, "true") }
                header {
                    string(
                        HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS,
                        containsStringIgnoringCase(SecurityConfig.CSRF_HEADER),
                    )
                }
            }
    }

    @Test
    fun `다른 출처의 CORS 요청은 거부한다`() {
        mockMvc
            .options("/api/v1/probe") {
                header(HttpHeaders.ORIGIN, "https://evil.example")
                header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
            }.andExpect {
                status { isForbidden() }
                header { doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN) }
            }
    }

    @Test
    fun `응답마다 JS가 읽을 수 있는 XSRF-TOKEN 쿠키를 준다`() {
        mockMvc.get("/api/v1/announcements").andExpect {
            cookie {
                exists(CSRF_COOKIE)
                httpOnly(CSRF_COOKIE, false)
            }
        }
    }

    @Test
    fun `보안 헤더가 기본으로 포함된다`() {
        mockMvc.get("/api/v1/probe").andExpect {
            header { string("X-Content-Type-Options", "nosniff") }
            header { exists("X-Frame-Options") }
        }
    }

    private companion object {
        const val WEB_ORIGIN = "http://localhost:3000"
        val SIGN_IN_FLOWS = listOf("/api/v1/auth/magic-links", "/api/v1/auth/sign-in")
    }
}
