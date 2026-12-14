package app.gettruffle.domain.auth.controller

import app.gettruffle.domain.auth.service.AuthRetention
import app.gettruffle.global.legal.LegalNotices
import app.gettruffle.global.security.SessionCookies
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.xsrf
import jakarta.servlet.http.Cookie
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.ResultActionsDsl
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@ExtendWith(OutputCaptureExtension::class)
class AuthApiTest : IntegrationTest() {
    @Autowired
    private lateinit var retention: AuthRetention

    @Test
    fun `매직 링크를 요청하면 202와 함께 클라이언트 콜백 링크를 메일로 보내고 DB에는 해시만 둔다`() {
        requestLink(" New@Example.com ").andExpect {
            status { isAccepted() }
            jsonPath("$.email") { value(NEW) }
            jsonPath("$.resendAfterSeconds") { value(60) }
            jsonPath("$.expiresInSeconds") { value(900) }
        }

        val mail = mailer.sentTo(NEW).single()
        assertTrue("http://localhost:3000/auth/callback?token=" in mail.text)
        assertTrue(LegalNotices.UNOFFICIAL in mail.text)
        val token = tokenIn(mail.text)
        val stored = jdbc.queryForObject("select token_hash from magic_link", ByteArray::class.java)
        assertEquals(32, stored?.size)
        assertFalse(String(checkNotNull(stored), Charsets.ISO_8859_1).contains(token))
    }

    @Test
    fun `가입한 주소와 처음 보는 주소에 같은 응답을 준다`() {
        createUser(email = MEMBER)

        val member = requestLink(MEMBER).andReturn().response
        val stranger = requestLink(NEW).andReturn().response

        assertEquals(member.status, stranger.status)
        assertEquals(member.contentAsString.replace(MEMBER, "x"), stranger.contentAsString.replace(NEW, "x"))
        val mails = listOf(MEMBER, NEW).map { mailer.sentTo(it).single() }
        assertEquals(mails[0].subject, mails[1].subject)
        assertEquals(mails[0].text.replace(TOKEN, "token="), mails[1].text.replace(TOKEN, "token="))
    }

    @Test
    fun `링크 요청·로그인·탈퇴 로그에 이메일과 토큰이 남지 않는다`(output: CapturedOutput) {
        val session = sessionCookie(NEW)
        val token = tokenIn(mailer.sentTo(NEW).last().text)

        mockMvc
            .delete("/api/v1/me") {
                cookie(session)
                with(xsrf())
            }.andExpect { status { isNoContent() } }

        assertFalse(NEW in output.all)
        assertFalse(token in output.all)
        assertFalse(session.value in output.all)
    }

    @Test
    fun `60초 안에 다시 요청하면 429이고 새 링크를 보내면 이전 링크는 닫힌다`() {
        requestLink(NEW).andExpect { status { isAccepted() } }
        val first = tokenIn(mailer.sentTo(NEW).last().text)

        clock.advance(Duration.ofSeconds(59))
        requestLink(NEW).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_TOO_SOON") }
        }

        clock.advance(Duration.ofSeconds(1))
        requestLink(NEW).andExpect { status { isAccepted() } }
        signIn(first, CONSENTS).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_INVALID") }
        }
        signIn(tokenIn(mailer.sentTo(NEW).last().text), CONSENTS).andExpect { status { isOk() } }
    }

    @Test
    fun `한 주소에 하루 10번까지 링크를 보낸다`() {
        repeat(10) {
            requestLink(NEW).andExpect { status { isAccepted() } }
            clock.advance(Duration.ofSeconds(61))
        }

        requestLink(NEW).andExpect {
            status { isTooManyRequests() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_DAILY_LIMIT") }
        }
        clock.advance(Duration.ofDays(1).minusSeconds(61 * 9L))
        requestLink(NEW).andExpect { status { isAccepted() } }
    }

    @Test
    fun `이메일 형식이 틀리면 400이다`() {
        // The last three pass a loose pattern but would be stored as one string and delivered to another mailbox.
        listOf(
            "not-an-email",
            "a@b",
            "two@@example.com",
            "x<victim@y.com>",
            "victim(c1)@y.com",
            "a,b@example.com",
        ).forEach { address ->
            requestLink(address).andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("USER_EMAIL_INVALID") }
            }
        }
        assertEquals(0, rows("magic_link"))
    }

    @Test
    fun `메일 서버가 거절하면 502이고 링크가 남지 않아 바로 다시 요청할 수 있다`() {
        mailer.refuseNext = true

        requestLink(NEW).andExpect {
            status { isBadGateway() }
            jsonPath("$.code") { value("AUTH_EMAIL_SEND_FAILED") }
        }

        assertEquals(0, rows("magic_link"))
        requestLink(NEW).andExpect { status { isAccepted() } }
    }

    @Test
    fun `메일 서버 응답이 아닌 오류로 보내지 못해도 링크가 남지 않아 바로 다시 요청할 수 있다`() {
        mailer.failNext = IllegalStateException("template failed")

        requestLink(NEW).andExpect { status { isInternalServerError() } }

        assertEquals(0, rows("magic_link"))
        requestLink(NEW).andExpect { status { isAccepted() } }
    }

    @Test
    fun `메일을 보내는 동안 DB 트랜잭션을 잡지 않는다`() {
        var transactionDuringSend: Boolean? = null
        mailer.onSend = { transactionDuringSend = TransactionSynchronizationManager.isActualTransactionActive() }

        requestLink(NEW).andExpect { status { isAccepted() } }

        assertEquals(false, transactionDuringSend)
    }

    @Test
    fun `새 링크 메일이 거절되면 이전 링크는 그대로 쓸 수 있다`() {
        requestLink(NEW).andExpect { status { isAccepted() } }
        val first = tokenIn(mailer.sentTo(NEW).last().text)
        clock.advance(Duration.ofSeconds(60))
        mailer.refuseNext = true

        requestLink(NEW).andExpect { status { isBadGateway() } }

        assertEquals(1, rows("magic_link"))
        signIn(first, CONSENTS).andExpect { status { isOk() } }
    }

    @Test
    fun `처음 보는 주소가 동의 없이 로그인하면 403이고 링크는 그대로라 동의 후 같은 링크로 가입한다`() {
        val token = linkFor(NEW)

        signIn(token, null).andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("AUTH_SIGN_UP_CONSENT_REQUIRED") }
        }
        signIn(token, """{"ageConfirmed14Plus":true,"termsAgreed":true,"privacyAgreed":false}""").andExpect {
            status { isForbidden() }
        }
        assertNull(jdbc.queryForObject("select used_at from magic_link", Any::class.java))

        signIn(token, CONSENTS).andExpect {
            status { isOk() }
            jsonPath("$.isNewUser") { value(true) }
            jsonPath("$.user.email") { value(NEW) }
            header { string(HttpHeaders.CACHE_CONTROL, "no-store") }
            cookie {
                exists(SessionCookies.NAME)
                httpOnly(SessionCookies.NAME, true)
                maxAge(SessionCookies.NAME, Duration.ofDays(180).seconds.toInt())
            }
        }
        val consents = jdbc.queryForList("select type, document_version from user_consent order by type")
        assertEquals(listOf("AGE_14_PLUS", "PRIVACY", "TERMS"), consents.map { it["type"] })
        assertTrue(consents.all { it["document_version"] == "draft-1" })
        assertEquals(listOf("SIGN_UP"), jdbc.queryForList("select type from activity_event", String::class.java))
    }

    @Test
    fun `맞춤 공고 메일은 가입할 때 직접 동의한 회원만 켜진 채로 시작하고 동의 기록이 남는다`() {
        signIn(linkFor(NEW), CONSENTS).andExpect { status { isOk() } }
        val declined = jdbc.queryForMap("select digest_enabled, reminder_enabled from app_user where email = ?", NEW)
        assertEquals(mapOf("digest_enabled" to false, "reminder_enabled" to false), declined)
        assertEquals(
            0,
            jdbc.queryForObject("select count(*) from user_consent where type = 'NOTIFICATION_MAIL'", Int::class.java),
        )

        val agreed = CONSENTS.replace("}", ""","notificationMailAgreed":true}""")
        signIn(linkFor(SECOND_NEW), agreed).andExpect { status { isOk() } }
        val opted =
            jdbc.queryForMap(
                "select digest_enabled, reminder_enabled from app_user where email = ?",
                SECOND_NEW,
            )
        assertEquals(mapOf("digest_enabled" to true, "reminder_enabled" to true), opted)
        val consent =
            jdbc.queryForMap(
                "select c.document_version, c.agreed_at from user_consent c join app_user u on u.id = c.user_id " +
                    "where u.email = ? and c.type = 'NOTIFICATION_MAIL'",
                SECOND_NEW,
            )
        assertEquals("draft-1", consent["document_version"])
        assertNotNull(consent["agreed_at"])
    }

    @Test
    fun `가입한 회원은 동의 없이 로그인하고 동의 기록이 늘지 않는다`() {
        createUser(email = MEMBER)

        signIn(linkFor(MEMBER), null).andExpect {
            status { isOk() }
            jsonPath("$.isNewUser") { value(false) }
        }

        assertEquals(0, rows("user_consent"))
        assertEquals(1, rows("app_user"))
    }

    @Test
    fun `쓴 링크와 만료된 링크는 401이다`() {
        val used = linkFor(MEMBER.also { createUser(email = it) })
        signIn(used, null).andExpect { status { isOk() } }
        signIn(used, null).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_INVALID") }
        }

        val late = linkFor(NEW)
        clock.advance(Duration.ofMinutes(15))
        signIn(late, CONSENTS).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_EXPIRED") }
        }
        signIn("unknown-token", CONSENTS).andExpect {
            status { isUnauthorized() }
            jsonPath("$.code") { value("AUTH_MAGIC_LINK_INVALID") }
        }
    }

    @Test
    fun `로그인 요청도 CSRF 토큰이 없으면 403이다`() {
        val token = linkFor(NEW)

        mockMvc
            .post("/api/v1/auth/sign-in") {
                contentType = MediaType.APPLICATION_JSON
                content = """{"token":"$token","consents":$CONSENTS}"""
            }.andExpect {
                status { isForbidden() }
                jsonPath("$.code") { value("CSRF_TOKEN_INVALID") }
            }
    }

    @Test
    fun `세션 쿠키로 내 정보를 보고 로그아웃하면 쿠키가 지워지고 세션도 사라진다`() {
        val session = sessionCookie(NEW)

        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect {
            status { isOk() }
            jsonPath("$.email") { value(NEW) }
        }
        mockMvc
            .post("/api/v1/auth/sign-out") {
                cookie(session)
                with(xsrf())
            }.andExpect {
                status { isNoContent() }
                cookie { maxAge(SessionCookies.NAME, 0) }
            }

        assertEquals(0, rows("user_session"))
        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `30일 동안 쓰지 않은 세션은 401이고 쓰면 기한이 늘어난다`() {
        val session = sessionCookie(NEW)

        clock.advance(Duration.ofDays(29))
        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect { status { isOk() } }
        clock.advance(Duration.ofDays(29))
        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect { status { isOk() } }
        assertNotNull(jdbc.queryForObject("select last_active_at from app_user", Any::class.java))

        clock.advance(Duration.ofDays(30))
        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `보관 기간 정리는 끝난 세션과 만료 후 7일 지난 링크만 지운다`() {
        sessionCookie(NEW)
        linkFor(MEMBER)
        val linkCreated = clock.instant()

        clock.set(linkCreated.plus(Duration.ofMinutes(15)).plus(Duration.ofDays(7)))
        retention.purge()
        assertEquals(2, rows("magic_link"))
        assertEquals(1, rows("user_session"))

        clock.advance(Duration.ofSeconds(1))
        retention.purge()
        assertEquals(0, rows("magic_link"))

        clock.advance(Duration.ofDays(30))
        retention.purge()
        assertEquals(0, rows("user_session"))
    }

    private fun requestLink(address: String): ResultActionsDsl =
        mockMvc.post("/api/v1/auth/magic-links") {
            with(xsrf())
            contentType = MediaType.APPLICATION_JSON
            content = json.writeValueAsString(mapOf("email" to address))
        }

    private fun signIn(
        token: String,
        consents: String?,
    ): ResultActionsDsl =
        mockMvc.post("/api/v1/auth/sign-in") {
            with(xsrf())
            contentType = MediaType.APPLICATION_JSON
            content = if (consents == null) """{"token":"$token"}""" else """{"token":"$token","consents":$consents}"""
        }

    private fun linkFor(address: String): String {
        requestLink(address).andExpect { status { isAccepted() } }
        return tokenIn(mailer.sentTo(address).last().text)
    }

    private fun sessionCookie(address: String): Cookie {
        val response = signIn(linkFor(address), CONSENTS).andExpect { status { isOk() } }.andReturn().response
        return checkNotNull(response.getCookie(SessionCookies.NAME))
    }

    private fun tokenIn(text: String): String = checkNotNull(TOKEN.find(text)).groupValues[1]

    private companion object {
        const val NEW = "new@example.com"
        const val MEMBER = "member@example.com"
        const val SECOND_NEW = "second-new@example.com"
        const val CONSENTS = """{"ageConfirmed14Plus":true,"termsAgreed":true,"privacyAgreed":true}"""
        val TOKEN = Regex("token=([A-Za-z0-9_-]+)")
    }
}
