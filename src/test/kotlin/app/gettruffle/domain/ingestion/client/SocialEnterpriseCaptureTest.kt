package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.test.fail

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class SocialEnterpriseCaptureTest {
    private val fixtureDirectory = Path.of("src/test/resources/fixtures/social-enterprise")
    private val fixtures = LiveCapture(BASE_URL, fixtureDirectory)

    // Announcement bodies are long HTML, so the full set stays in build/ for analysis only.
    private val dumpDirectory = Path.of("build/live-capture/social-enterprise")
    private val dump = LiveCapture(BASE_URL, dumpDirectory)

    @Test
    fun `사회적기업진흥원 공고 전체를 분석용으로 받고 일부를 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        for (page in 1..MAX_PAGES) {
            val name = "page$page.json"
            dump.capture(name, OPERATION, key, "pageNo" to "$page", "numOfRows" to "$PER_PAGE")
            if (items(data(dumpDirectory.resolve(name))) < PER_PAGE) break
        }
        fixtures.capture("announcements-page1.json", OPERATION, key, "pageNo" to "1", "numOfRows" to "$FIXTURE_ROWS")
        data(fixtureDirectory.resolve("announcements-page1.json"))
        fixtures.capture("announcements-past-last-page.json", OPERATION, key, "pageNo" to "9999", "numOfRows" to "10")
        fixtures.capture(
            "error-unregistered-key.json",
            OPERATION,
            "unregistered-key",
            "pageNo" to "1",
            "numOfRows" to "1",
        )
    }

    // An error body must never be kept as a data page; it is set aside as .error for diagnosis and the run fails.
    private fun data(file: Path): JsonNode {
        val root = TEST_JSON.readTree(Files.readString(file)).path("response")
        if (root.path("header").path("resultCode").asString("") != "00") {
            Files.move(file, file.resolveSibling("${file.fileName}.error"), StandardCopyOption.REPLACE_EXISTING)
            fail("${file.fileName} is not a data page; moved aside")
        }
        return root
    }

    private fun items(root: JsonNode): Int {
        val item = root.path("body").path("items").path("item")
        return if (item.isArray) {
            item.size()
        } else if (item.isObject) {
            1
        } else {
            0
        }
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B552745/pmPbancService"
        const val OPERATION = "/pmPbancList"
        const val PER_PAGE = 100
        const val MAX_PAGES = 30
        const val FIXTURE_ROWS = 60
    }
}
