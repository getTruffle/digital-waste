package app.gettruffle.domain.auth.config

import org.junit.jupiter.api.Test
import org.springframework.mock.env.MockEnvironment
import java.time.Duration
import kotlin.test.assertFailsWith

class AuthSettingsCheckTest {
    @Test
    fun `링크 로그는 로컬 실행과 로컬 메일 서버에서만 켤 수 있다`() {
        AuthSettingsCheck(properties(logLinks = true), environment("local", "localhost"))

        assertFailsWith<IllegalArgumentException> {
            AuthSettingsCheck(properties(logLinks = true), environment("local", "smtp.example.com"))
        }
        assertFailsWith<IllegalArgumentException> {
            AuthSettingsCheck(properties(logLinks = true), environment("prod", "localhost"))
        }
    }

    @Test
    fun `로컬·테스트가 아니면 임시 동의 문서 버전으로 시작하지 않는다`() {
        AuthSettingsCheck(properties(version = "draft-1"), environment("test", "localhost"))
        AuthSettingsCheck(properties(version = "2027-01-01"), environment("prod", "smtp.example.com"))

        assertFailsWith<IllegalArgumentException> {
            AuthSettingsCheck(properties(version = "draft-1"), environment("prod", "smtp.example.com"))
        }
        // The optional mail consent is a document too.
        val mailDraft =
            properties(version = "2027-01-01").let {
                it.copy(consentVersions = it.consentVersions.copy(notificationMail = "draft-1"))
            }
        assertFailsWith<IllegalArgumentException> {
            AuthSettingsCheck(
                mailDraft,
                environment("prod", "smtp.example.com"),
            )
        }
    }

    private fun environment(
        profile: String,
        mailHost: String,
    ) = MockEnvironment().apply {
        setActiveProfiles(profile)
        setProperty("spring.mail.host", mailHost)
    }

    private fun properties(
        logLinks: Boolean = false,
        version: String = "draft-1",
    ) = AuthProperties(
        session = AuthProperties.SessionPolicy(Duration.ofDays(30), Duration.ofDays(180)),
        magicLink = AuthProperties.MagicLinkPolicy(Duration.ofMinutes(15), Duration.ofSeconds(60), 10, logLinks),
        consentVersions = AuthProperties.ConsentVersions(version, version, version, version),
    )
}
