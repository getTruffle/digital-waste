package app.gettruffle.global.config

import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class DeploySettingsCheckTest {
    @Test
    fun `프로필 없이는 시작하지 않는다`() {
        assertFailsWith<IllegalArgumentException> { DeploySettingsCheck(server(), MockEnvironment()) }
    }

    @Test
    fun `로컬과 테스트는 http localhost와 Secure 없는 쿠키를 쓸 수 있다`() {
        DeploySettingsCheck(developer(), environment("local"))
        DeploySettingsCheck(developer(), environment("test"))
    }

    @Test
    fun `서버는 Secure 쿠키와 공개 호스트의 https 주소만 받는다`() {
        DeploySettingsCheck(server(), environment("prod"))

        assertFailsWith<IllegalArgumentException> {
            DeploySettingsCheck(server().copy(cookieSecure = false), environment("prod"))
        }
        assertFailsWith<IllegalArgumentException> {
            DeploySettingsCheck(server().copy(clientUrl = "http://localhost:3000"), environment("prod"))
        }
        assertFailsWith<IllegalArgumentException> {
            DeploySettingsCheck(server().copy(origins = listOf("http://gettruffle.app")), environment("prod"))
        }
    }

    @Test
    fun `CSRF 쿠키 도메인은 웹 주소를 덮는 도메인이어야 한다`() {
        server().copy(csrfCookieDomain = "gettruffle.app")

        assertFailsWith<IllegalArgumentException> { server().copy(csrfCookieDomain = "example.com") }
        assertFailsWith<IllegalArgumentException> { server().copy(csrfCookieDomain = ".gettruffle.app") }
        assertFailsWith<IllegalArgumentException> { server().copy(csrfCookieDomain = "https://gettruffle.app") }
    }

    @Test
    fun `빈 CSRF 쿠키 도메인은 도메인 없음이다`() {
        assertNull(server().copy(csrfCookieDomain = "").cookieDomain)
        assertNull(server().copy(csrfCookieDomain = "  ").cookieDomain)
        assertEquals("gettruffle.app", server().copy(csrfCookieDomain = "gettruffle.app").cookieDomain)
    }

    private fun environment(profile: String) = MockEnvironment().apply { setActiveProfiles(profile) }

    private fun developer() =
        WebProperties(listOf("http://localhost:3000"), "http://localhost:3000", cookieSecure = false)

    private fun server() =
        WebProperties(listOf("https://gettruffle.app"), "https://gettruffle.app", cookieSecure = true)
}
