package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class YouthCenterCaptureTest {
    private val fixtureDirectory = Path.of("src/test/resources/fixtures/youth-center")
    private val fixtures = LiveCapture(BASE_URL, fixtureDirectory, KEY_PARAM)

    // The whole list stays in build/ for analysis; only small pages become fixtures.
    private val dumpDirectory = Path.of("build/live-capture/youth-center")
    private val dump = LiveCapture(BASE_URL, dumpDirectory, KEY_PARAM)

    @Test
    fun `온통청년 청년정책 전체를 분석용으로 받고 일부를 fixture로 저장한다`() {
        val key = LocalSecrets.require("YOUTH_CENTER_API_KEY")

        for (page in 1..MAX_PAGES) {
            val name = "page$page.json"
            dump.capture(name, OPERATION, key, *list(page, PER_PAGE))
            if (items(dumpDirectory.resolve(name)) < PER_PAGE) break
        }
        fixtures.capture("policies-page1.json", OPERATION, key, *list(1, FIXTURE_ROWS))
        fixtures.capture("policies-past-last-page.json", OPERATION, key, *list(9999, FIXTURE_ROWS))
        val first = first(fixtureDirectory.resolve("policies-page1.json"))
        if (first != null) {
            fixtures.capture(
                "policy-detail.json",
                OPERATION,
                key,
                "pageType" to "2",
                "rtnType" to "json",
                "plcyNo" to first,
            )
        }
        fixtures.capture("error-unregistered-key.json", OPERATION, "unregistered-key", *list(1, 1))
    }

    private fun list(
        page: Int,
        size: Int,
    ) = arrayOf("pageType" to "1", "rtnType" to "json", "pageNum" to "$page", "pageSize" to "$size")

    private fun items(file: Path): Int =
        TEST_JSON
            .readTree(Files.readString(file))
            .path("result")
            .path("youthPolicyList")
            .size()

    private fun first(file: Path): String? =
        TEST_JSON
            .readTree(Files.readString(file))
            .path("result")
            .path("youthPolicyList")
            .path(0)
            .path("plcyNo")
            .asString(null)

    private companion object {
        const val BASE_URL = "https://www.youthcenter.go.kr"
        const val OPERATION = "/go/ythip/getPlcy"
        const val KEY_PARAM = "apiKeyNm"
        const val PER_PAGE = 100
        const val MAX_PAGES = 60
        const val FIXTURE_ROWS = 10
    }
}
