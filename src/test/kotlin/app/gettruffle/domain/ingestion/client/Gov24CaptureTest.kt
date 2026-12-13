package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.fail

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class Gov24CaptureTest {
    private val fixtureDirectory = Path.of("src/test/resources/fixtures/gov24")
    private val fixtures = LiveCapture(BASE_URL, fixtureDirectory)

    // Every page of every operation is far too large for the repository, so the full set stays in build/ for analysis.
    private val dumpDirectory = Path.of("build/live-capture/gov24")
    private val dump = LiveCapture(BASE_URL, dumpDirectory)

    @Test
    fun `보조금24 전체 응답을 분석용으로 받고 오류·빈 페이지를 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        OPERATIONS.forEach { operation ->
            for (page in 1..MAX_PAGES) {
                val name = "$operation-page$page.json"
                dump.capture(name, "$PATH/$operation", key, JSON, "page" to "$page", "perPage" to "$PER_PAGE")
                if (data(dumpDirectory.resolve(name)).path("currentCount").asInt(0) < PER_PAGE) break
            }
        }
        fixtures.capture(
            "error-unregistered-key.json",
            "$PATH/serviceList",
            "unregistered-key",
            JSON,
            "page" to "1",
            "perPage" to "1",
        )
        // Captured on 2026-12-13 right after the dataset was requested: a known key without access to this API.
        fixtures.capture("error-not-subscribed.json", "$PATH/serviceList", key, JSON, "page" to "1", "perPage" to "1")
        fixtures.capture(
            "service-list-empty.json",
            "$PATH/serviceList",
            key,
            JSON,
            "page" to "999",
            "perPage" to "$PER_PAGE",
        )
        data(fixtureDirectory.resolve("service-list-empty.json"))
        // The three lists come in the same service order, so the first page of each joins into complete services.
        FIXTURE_PAGES.forEach { (operation, name) ->
            fixtures.capture(name, "$PATH/$operation", key, JSON, "page" to "1", "perPage" to "$FIXTURE_PAGE_SIZE")
            data(fixtureDirectory.resolve(name))
        }
    }

    // An error body must never be kept as a data page, so it is removed and the run fails.
    private fun data(file: Path): JsonNode {
        val root = TEST_JSON.readTree(Files.readString(file))
        if (root.has("code")) {
            Files.delete(file)
            fail("${file.fileName} is an error response (code ${root.path("code").asString("")}); not kept")
        }
        return root
    }

    private companion object {
        const val BASE_URL = "https://api.odcloud.kr/api"
        const val PATH = "/gov24/v3"
        const val PER_PAGE = 1000
        const val MAX_PAGES = 30
        val OPERATIONS = listOf("serviceList", "serviceDetail", "supportConditions")
        const val FIXTURE_PAGE_SIZE = 300
        val FIXTURE_PAGES =
            listOf(
                "serviceList" to "service-list-page1.json",
                "serviceDetail" to "service-detail-page1.json",
                "supportConditions" to "support-conditions-page1.json",
            )
        val JSON = "returnType" to "JSON"
    }
}
