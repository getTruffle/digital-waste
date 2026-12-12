package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class BizinfoCaptureTest {
    private val live = LiveCapture(BASE_URL, Path.of("src/test/resources/fixtures/bizinfo"))

    @Test
    fun `기업마당 공고 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        live.capture("announcements-page1.json", OPERATION, key, JSON, "pageNo" to "1", "numOfRows" to "20")
        live.capture("announcements-all.json", OPERATION, key, JSON, "pageNo" to "1", "numOfRows" to "1000")
        live.capture("announcements-all-page2.json", OPERATION, key, JSON, "pageNo" to "2", "numOfRows" to "1000")
        live.capture("announcements-past-last-page.json", OPERATION, key, JSON, "pageNo" to "9999", "numOfRows" to "20")
        live.capture(
            "error-unregistered-key.json",
            OPERATION,
            "unregistered-key",
            JSON,
            "pageNo" to "1",
            "numOfRows" to "1",
        )
        live.capture(
            "error-unregistered-key.xml",
            OPERATION,
            "unregistered-key",
            XML,
            "pageNo" to "1",
            "numOfRows" to "1",
        )
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/1421000/bizinfo"
        const val OPERATION = "/pblancBsnsService"
        val JSON = "dataType" to "json"
        val XML = "dataType" to "xml"
    }
}
