package app.gettruffle.support

import app.gettruffle.global.security.SecurityConfig
import jakarta.servlet.http.Cookie
import org.springframework.test.web.servlet.request.RequestPostProcessor

const val CSRF_COOKIE = "XSRF-TOKEN"

// Spring Security's csrf() post-processor swaps the filter's repository for the whole cached context,
// so tests send the real double-submit cookie and header instead.
fun xsrf(token: String = "test-csrf-token"): RequestPostProcessor =
    RequestPostProcessor { request ->
        request.setCookies(*request.cookies.orEmpty(), Cookie(CSRF_COOKIE, token))
        request.addHeader(SecurityConfig.CSRF_HEADER, token)
        request
    }
