package app.gettruffle.global.config

import app.gettruffle.global.security.SessionCookies
import app.gettruffle.support.IntegrationTest
import org.junit.jupiter.api.Test
import org.springframework.test.web.servlet.get
import kotlin.test.assertEquals

class OpenApiTest : IntegrationTest() {
    @Test
    fun `세션 쿠키 인증 방식이 명세에 들어 있다`() {
        val spec =
            json.readTree(
                mockMvc
                    .get("/v3/api-docs")
                    .andReturn()
                    .response.contentAsString,
            )

        val session = spec["components"]["securitySchemes"]["session"]
        assertEquals("cookie", session["in"].asString())
        assertEquals(SessionCookies.NAME, session["name"].asString())
        assertEquals("Truffle API", spec["info"]["title"].asString())
    }
}
