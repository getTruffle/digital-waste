package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.fail

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class BizinfoEventCaptureTest {
    private val directory = Path.of("src/test/resources/fixtures/bizinfo-event")
    private val live = LiveCapture(BASE_URL, directory)

    @Test
    fun `기업마당 행사정보 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        for (page in 1..MAX_PAGES) {
            val name = "events-page$page.json"
            live.capture(name, OPERATION, key, JSON, "pageNo" to "$page", "numOfRows" to "$PER_PAGE")
            val body = TEST_JSON.readTree(Files.readString(directory.resolve(name))).path("response")
            if (body.path("header").path("resultCode").asString("") != "00") {
                Files.delete(directory.resolve(name))
                fail("$name is not a data page; not kept")
            }
            val items = body.path("body").path("items").path("item")
            if ((if (items.isArray) items.size() else 1) < PER_PAGE) break
        }
        live.capture("events-past-last-page.json", OPERATION, key, JSON, "pageNo" to "9999", "numOfRows" to "20")
        live.capture(
            "error-unregistered-key.json",
            OPERATION,
            "unregistered-key",
            JSON,
            "pageNo" to "1",
            "numOfRows" to "1",
        )
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B554618/bizinfo"
        const val OPERATION = "/eventService"
        const val PER_PAGE = 1000
        const val MAX_PAGES = 5
        val JSON = "dataType" to "json"
    }
}
