package app.gettruffle.support

import app.gettruffle.TestcontainersConfiguration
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(
    TestcontainersConfiguration::class,
    MutableClockConfiguration::class,
    FakeMailConfiguration::class,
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
        authRateLimiter.reset()
        clock.set(DEFAULT_NOW)
    }
}
