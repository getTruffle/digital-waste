package app.gettruffle.support

import app.gettruffle.TestcontainersConfiguration
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.global.ratelimit.AuthRateLimiter
import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.context.ActiveProfiles
import org.springframework.test.web.servlet.MockMvc
import tools.jackson.databind.json.JsonMapper
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(
    TestcontainersConfiguration::class,
    MutableClockConfiguration::class,
    FakeMailConfiguration::class,
    FakeIngestionConfiguration::class,
    FakeAnalysisConfiguration::class,
)
abstract class IntegrationTest {
    @Autowired
    protected lateinit var mockMvc: MockMvc

    @Autowired
    protected lateinit var mailer: FakeMailer

    @Autowired
    protected lateinit var json: JsonMapper

    @Autowired
    protected lateinit var jdbc: JdbcTemplate

    @Autowired
    protected lateinit var clock: MutableClock

    @Autowired
    protected lateinit var fakeSource: FakeAnnouncementSource

    @Autowired
    protected lateinit var fakeModel: FakeLanguageModel

    @Autowired
    private lateinit var authRateLimiter: AuthRateLimiter

    @BeforeEach
    fun cleanDatabase() {
        val tables =
            jdbc.queryForList(
                """
                select quote_ident(tablename) from pg_tables
                where schemaname = current_schema() and tablename <> 'flyway_schema_history'
                """.trimIndent(),
                String::class.java,
            )
        if (tables.isNotEmpty()) jdbc.execute("truncate table ${tables.joinToString()} cascade")
        mailer.clear()
        fakeSource.reset()
        fakeModel.reset()
        authRateLimiter.reset()
        clock.set(DEFAULT_NOW)
    }

    protected fun createUser(
        email: String = "member-${UUID.randomUUID()}@example.com",
        createdAt: Instant = DEFAULT_NOW,
    ): UUID {
        val id = UUID.randomUUID()
        val at = createdAt.atOffset(ZoneOffset.UTC)
        jdbc.update(
            """
            insert into app_user (id, email, digest_enabled, reminder_enabled, mail_status, created_at, updated_at)
            values (?, ?, false, false, 'ACTIVE', ?, ?)
            """.trimIndent(),
            id,
            email,
            at,
            at,
        )
        return id
    }

    protected fun createBookmark(
        userId: UUID,
        announcementId: UUID,
        savedAt: Instant = DEFAULT_NOW,
    ) {
        val at = savedAt.atOffset(ZoneOffset.UTC)
        jdbc.update(
            "insert into bookmark (id, user_id, announcement_id, created_at, updated_at) values (?, ?, ?, ?, ?)",
            UUID.randomUUID(),
            userId,
            announcementId,
            at,
            at,
        )
    }

    // A finished analysis written the way AnalysisQueue.succeed stores a real result, for the announcement's current text.
    protected fun createAnalysis(
        announcementId: UUID,
        conditions: ExtractedConditions,
        model: String = "test-model",
        promptVersion: String = "v4",
    ) {
        val at = DEFAULT_NOW.atOffset(ZoneOffset.UTC)
        jdbc.update(
            """
            insert into announcement_analysis (
                id, announcement_id, content_hash, prompt_version, status, attempts, summary, conditions, flags, model,
                completed_at, created_at, updated_at
            )
            select ?, a.id, a.content_hash, ?, 'SUCCEEDED', 1, cast(? as jsonb), cast(? as jsonb),
                '{"truncated":false}'::jsonb, ?, ?, ?, ?
            from announcement a where a.id = ?
            """.trimIndent(),
            UUID.randomUUID(),
            promptVersion,
            """{"target":"청년","benefit":"지원","documents":[],"newLoan":false,"applicantType":"individual"}""",
            json.writeValueAsString(conditions),
            model,
            at,
            at,
            at,
            announcementId,
        )
    }

    protected fun rows(table: String): Int =
        checkNotNull(jdbc.queryForObject("select count(*) from $table", Int::class.java))

    protected fun createAnnouncement(
        title: String = "2027년 예비창업패키지 예비창업자 모집",
        externalId: String = UUID.randomUUID().toString(),
        applyStartDate: LocalDate? = LocalDate.parse("2026-12-01"),
        applyEndDate: LocalDate? = LocalDate.parse("2026-12-31"),
        rolling: Boolean = false,
        firstSeenAt: Instant = DEFAULT_NOW,
        bodyText: String = "공고 본문",
        source: String = "K_STARTUP",
    ): UUID {
        val id = UUID.randomUUID()
        jdbc.update(
            """
            insert into announcement (
                id, source, external_id, title, organization, category, apply_start_date, apply_end_date, rolling,
                original_url, body_text, source_hints, raw_payload, content_hash, first_seen_at, last_seen_at,
                created_at, updated_at
            )
            values (?, ?, ?, ?, '창업진흥원', '사업화', ?, ?, ?, ?, ?, '{"schemaVersion":1}'::jsonb,
                '{}'::jsonb, ?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            source,
            externalId,
            title,
            applyStartDate,
            applyEndDate,
            rolling,
            "https://www.k-startup.go.kr/web/contents/bizpbanc-ongoing.do?schM=view&pbancSn=$externalId",
            bodyText,
            "0".repeat(64),
            firstSeenAt.atOffset(ZoneOffset.UTC),
            firstSeenAt.atOffset(ZoneOffset.UTC),
            firstSeenAt.atOffset(ZoneOffset.UTC),
            firstSeenAt.atOffset(ZoneOffset.UTC),
        )
        return id
    }
}
