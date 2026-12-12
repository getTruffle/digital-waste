package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class KStartupCaptureTest {
    private val live = LiveCapture(BASE_URL, Path.of("src/test/resources/fixtures/kstartup"))

    @Test
    fun `K-Startup 공고 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        live.capture("announcements-open.json", OPERATION, key, JSON, OPEN, "page" to "1", "perPage" to "20")
        live.capture("announcements-open-all.json", OPERATION, key, JSON, OPEN, "page" to "1", "perPage" to "500")
        live.capture("announcements-closed.json", OPERATION, key, JSON, CLOSED, "page" to "1", "perPage" to "5")
        live.capture(
            "announcements-past-last-page.json",
            OPERATION,
            key,
            JSON,
            OPEN,
            "page" to "9999",
            "perPage" to "20",
        )
        live.capture("error-unregistered-key.json", OPERATION, BAD_KEY, JSON, "page" to "1", "perPage" to "1")
        live.capture("error-unregistered-key.xml", OPERATION, BAD_KEY, XML, "page" to "1", "perPage" to "1")
        live.capture("error-missing-key.json", OPERATION, null, JSON, "page" to "1", "perPage" to "1")
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B552735/kisedKstartupService02"
        const val OPERATION = "/getAnnouncementInformation02"
        const val BAD_KEY = "unregistered-key"
        val JSON = "returnType" to "json"
        val XML = "returnType" to "xml"
        val OPEN = "cond[rcrt_prgs_yn::EQ]" to "Y"
        val CLOSED = "cond[rcrt_prgs_yn::EQ]" to "N"
    }
}
