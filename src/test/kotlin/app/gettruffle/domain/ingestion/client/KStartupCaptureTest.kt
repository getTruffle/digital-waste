package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import org.springframework.web.client.RestClient
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertFalse

// Run with ./gradlew liveTest only, after the owner approves. Existing fixtures are kept: a changed format gets a new
// file, not an overwrite. Email local parts are masked because announcements sometimes list private accounts.
@Tag("live")
class KStartupCaptureTest {
    private val log = LoggerFactory.getLogger(javaClass)
    private val client = RestClient.builder().baseUrl(BASE_URL).build()

    @Test
    fun `K-Startup 공고 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        capture("announcements-open", key, "json", OPEN, "page" to "1", "perPage" to "20")
        capture("announcements-open-all", key, "json", OPEN, "page" to "1", "perPage" to "500")
        capture("announcements-closed", key, "json", "cond[rcrt_prgs_yn::EQ]" to "N", "page" to "1", "perPage" to "5")
        capture("announcements-past-last-page", key, "json", OPEN, "page" to "9999", "perPage" to "20")
        capture("error-unregistered-key", "unregistered-key", "json", "page" to "1", "perPage" to "1")
        capture("error-unregistered-key", "unregistered-key", "xml", "page" to "1", "perPage" to "1")
        capture("error-missing-key", null, "json", "page" to "1", "perPage" to "1")
    }

    private fun capture(
        name: String,
        serviceKey: String?,
        returnType: String,
        vararg params: Pair<String, String>,
    ) {
        val file = FIXTURES.resolve("$name.$returnType")
        if (Files.exists(file)) {
            log.info("{} exists, kept", file.fileName)
            return
        }
        val captured =
            client
                .get()
                .uri { builder ->
                    builder.path(OPERATION).queryParam("returnType", returnType)
                    serviceKey?.let { builder.queryParam("serviceKey", "{serviceKey}") }
                    params.forEach { (key, value) -> builder.queryParam(key, value) }
                    builder.build(mapOf("serviceKey" to serviceKey))
                }.exchange { _, response ->
                    Captured(response.statusCode.value(), response.bodyTo(String::class.java).orEmpty())
                }
        serviceKey?.let {
            assertFalse(
                captured.body.contains(it),
                "$name echoes the service key; refusing to store it",
            )
        }

        Files.createDirectories(FIXTURES)
        Files.writeString(file, EMAIL_LOCAL_PART.replace(captured.body, "masked@"))
        log.info("{} -> status={} bytes={}", file.fileName, captured.status, captured.body.length)
    }

    private data class Captured(
        val status: Int,
        val body: String,
    )

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B552735/kisedKstartupService02"
        const val OPERATION = "/getAnnouncementInformation02"
        val OPEN = "cond[rcrt_prgs_yn::EQ]" to "Y"
        val FIXTURES: Path = Path.of("src/test/resources/fixtures/kstartup")
        val EMAIL_LOCAL_PART = Regex("""[A-Za-z0-9._%+-]+@(?=[A-Za-z0-9.-]+\.[A-Za-z]{2,})""")
    }
}
