package app.gettruffle.domain.user.controller

import app.gettruffle.domain.user.service.UserRetention
import app.gettruffle.global.security.SessionCookies
import app.gettruffle.support.IntegrationTest
import app.gettruffle.support.asUser
import app.gettruffle.support.xsrf
import jakarta.servlet.http.Cookie
import org.hamcrest.Matchers.contains
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.delete
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID
import kotlin.test.assertEquals

class MeApiTest : IntegrationTest() {
    @Autowired
    private lateinit var retention: UserRetention

    @Test
    fun `로그인하지 않으면 내 정보 경로는 401이다`() {
        listOf("/api/v1/me", "/api/v1/me/profile", "/api/v1/me/notification-settings").forEach { path ->
            mockMvc.get(path).andExpect { status { isUnauthorized() } }
        }
    }

    @Test
    fun `내 정보는 id·이메일·가입 시각만 돌려준다`() {
        val userId = createUser(email = "me@example.com")

        mockMvc.get("/api/v1/me") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.id") { value(userId.toString()) }
            jsonPath("$.email") { value("me@example.com") }
            jsonPath("$.createdAt") { value("2026-12-14T00:00:00Z") }
        }
    }

    @Test
    fun `프로필은 처음에 비어 있고 바꾸면 바뀐 값을 돌려주며 관심 분야 중복은 하나로 친다`() {
        val userId = createUser()

        mockMvc.get("/api/v1/me/profile") { with(asUser(userId)) }.andExpect {
            status { isOk() }
            jsonPath("$.ageBand") { value(null) }
            jsonPath("$.interests.length()") { value(0) }
        }
        updateProfile(
            userId,
            """{"ageBand":"age_25_29","region":"jeonnam_gwangju","startupStage":"years_1_to_3","interests":["loan","r_and_d","loan"]}""",
        ).andExpect {
            status { isOk() }
            jsonPath("$.ageBand") { value("age_25_29") }
            jsonPath("$.region") { value("jeonnam_gwangju") }
            jsonPath("$.startupStage") { value("years_1_to_3") }
            jsonPath("$.interests") { value(contains("loan", "r_and_d")) }
        }
        updateProfile(
            userId,
            """{"ageBand":null,"region":"seoul","startupStage":null,"interests":["housing"]}""",
        ).andExpect {
            status { isOk() }
            jsonPath("$.ageBand") { value(null) }
            jsonPath("$.interests") { value(contains("housing")) }
        }
        assertEquals(1, rows("user_interest"))
    }

    @Test
    fun `현재 상태·학교급·업종과 창업 계획 없음은 선택으로 저장하고 돌려준다`() {
        val userId = createUser()

        updateProfile(
            userId,
            """{"ageBand":"age_20_24","region":"busan","startupStage":"none","interests":[],"statuses":["student","job_seeking","student"],"schoolLevel":"university","industry":"it_software"}""",
        ).andExpect {
            status { isOk() }
            jsonPath("$.startupStage") { value("none") }
            jsonPath("$.statuses") { value(contains("student", "job_seeking")) }
            jsonPath("$.schoolLevel") { value("university") }
            jsonPath("$.industry") { value("it_software") }
        }
        updateProfile(userId, """{"ageBand":null,"region":null,"startupStage":null,"interests":[]}""").andExpect {
            jsonPath("$.statuses.length()") { value(0) }
            jsonPath("$.schoolLevel") { value(null) }
        }
    }

    @Test
    fun `프로필에 정해진 값 밖의 항목이나 모르는 필드를 보내면 400이다`() {
        val userId = createUser()

        updateProfile(userId, """{"ageBand":"age_99","region":null,"startupStage":null,"interests":[]}""").andExpect {
            status { isBadRequest() }
        }
        updateProfile(
            userId,
            """{"ageBand":null,"region":null,"startupStage":null,"interests":[],"schoolName":"x"}""",
        ).andExpect {
            status { isBadRequest() }
        }
    }

    @Test
    fun `알림 설정을 읽고 바꿀 수 있다`() {
        // A member who agreed to mail at sign-up (createUser starts with both on).
        val userId = createUser()

        mockMvc.get("/api/v1/me/notification-settings") { with(asUser(userId)) }.andExpect {
            jsonPath("$.digest") { value(true) }
            jsonPath("$.reminder") { value(true) }
        }
        mockMvc
            .put("/api/v1/me/notification-settings") {
                with(asUser(userId))
                contentType = MediaType.APPLICATION_JSON
                content = """{"digest":false,"reminder":true}"""
            }.andExpect {
                status { isOk() }
                jsonPath("$.digest") { value(false) }
                jsonPath("$.reminder") { value(true) }
            }
    }

    @Test
    fun `탈퇴하면 매직 링크까지 내 데이터가 모두 사라지고 다른 회원 데이터는 그대로다`() {
        val leaving = signUp("leaving@example.com")
        val staying = signUp("staying@example.com")
        updateProfile(leaving, """{"ageBand":"age_30_34","region":"seoul","startupStage":null,"interests":["loan"]}""")
        updateProfile(staying, """{"ageBand":"age_30_34","region":"busan","startupStage":null,"interests":["loan"]}""")
        val announcementId = createAnnouncement()
        createBookmark(leaving, announcementId)
        createBookmark(staying, announcementId)
        clock.advance(Duration.ofMinutes(2))
        requestLink("leaving@example.com")

        mockMvc.delete("/api/v1/me") { with(asUser(leaving)) }.andExpect {
            status { isNoContent() }
            cookie { maxAge(SessionCookies.NAME, 0) }
        }

        listOf(
            "app_user" to 1,
            "user_interest" to 1,
            "user_consent" to 3,
            "user_session" to 1,
            "bookmark" to 1,
        ).forEach { (table, left) ->
            assertEquals(left, rows(table), table)
        }
        assertEquals(
            0,
            jdbc.queryForObject("select count(*) from user_consent where user_id = ?", Int::class.java, leaving),
        )
        assertEquals(
            listOf("staying@example.com"),
            jdbc.queryForList("select email from magic_link", String::class.java),
        )
        assertEquals(listOf(leaving), jdbc.queryForList("select user_id from withdrawal_log", UUID::class.java))
        assertEquals(
            listOf("SIGN_UP", "SIGN_UP", "WITHDRAW"),
            jdbc.queryForList("select type from activity_event order by type", String::class.java),
        )
        assertEquals(
            0,
            jdbc.queryForObject("select count(*) from withdrawal_log where user_id = ?", Int::class.java, staying),
        )
    }

    @Test
    fun `탈퇴한 회원의 세션 쿠키는 더는 쓸 수 없다`() {
        val session = sessionCookie("leaving@example.com")

        mockMvc
            .delete("/api/v1/me") {
                cookie(session)
                with(xsrf())
            }.andExpect { status { isNoContent() } }

        mockMvc.get("/api/v1/me") { cookie(session) }.andExpect { status { isUnauthorized() } }
    }

    @Test
    fun `보관 기간 정리는 30일 지난 탈퇴 기록과 1년 지난 활동 기록만 지운다`() {
        val now = clock.instant()
        insertWithdrawal(now.minus(Duration.ofDays(30)))
        insertWithdrawal(now.minus(Duration.ofDays(30)).minusSeconds(1))
        insertActivity(now.minus(Duration.ofDays(365)))
        insertActivity(now.minus(Duration.ofDays(365)).minusSeconds(1))

        retention.purge()

        assertEquals(1, rows("withdrawal_log"))
        assertEquals(1, rows("activity_event"))
    }

    private fun updateProfile(
        userId: UUID,
        body: String,
    ) = mockMvc.put("/api/v1/me/profile") {
        with(asUser(userId))
        contentType = MediaType.APPLICATION_JSON
        content = body
    }

    private fun requestLink(address: String) =
        mockMvc
            .post("/api/v1/auth/magic-links") {
                with(xsrf())
                contentType = MediaType.APPLICATION_JSON
                content = """{"email":"$address"}"""
            }.andExpect { status { isAccepted() } }

    // Through the real endpoints, so consents, a session and a used link exist like they would in production.
    private fun signUp(address: String): UUID {
        sessionCookie(address)
        return checkNotNull(jdbc.queryForObject("select id from app_user where email = ?", UUID::class.java, address))
    }

    private fun sessionCookie(address: String): Cookie {
        requestLink(address)
        val token =
            checkNotNull(
                Regex("token=([A-Za-z0-9_-]+)").find(mailer.sentTo(address).last().text),
            ).groupValues[1]
        val response =
            mockMvc
                .post("/api/v1/auth/sign-in") {
                    with(xsrf())
                    contentType = MediaType.APPLICATION_JSON
                    content =
                        """{"token":"$token","consents":{"ageConfirmed14Plus":true,"termsAgreed":true,"privacyAgreed":true}}"""
                }.andExpect { status { isOk() } }
                .andReturn()
                .response
        return checkNotNull(response.getCookie(SessionCookies.NAME))
    }

    private fun insertWithdrawal(at: Instant) {
        val time = at.atOffset(ZoneOffset.UTC)
        jdbc.update(
            "insert into withdrawal_log (id, user_id, deleted_at, created_at, updated_at) values (?, ?, ?, ?, ?)",
            UUID.randomUUID(),
            UUID.randomUUID(),
            time,
            time,
            time,
        )
    }

    private fun insertActivity(at: Instant) {
        val time = at.atOffset(ZoneOffset.UTC)
        jdbc.update(
            "insert into activity_event (id, type, occurred_at, created_at, updated_at) values (?, 'SIGN_UP', ?, ?, ?)",
            UUID.randomUUID(),
            time,
            time,
            time,
        )
    }
}
