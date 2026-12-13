package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class ScholarshipCaptureTest {
    private val directory = Path.of("src/test/resources/fixtures/scholarship")
    private val api = LiveCapture("https://api.odcloud.kr/api", directory)
    private val docs = LiveCapture("https://infuser.odcloud.kr", directory)

    @Test
    fun `한국장학재단 학자금지원정보 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        docs.capture("oas-university.json", "/oas/docs", null, "namespace" to "15028252/v1")
        docs.capture("oas-high-school.json", "/oas/docs", null, "namespace" to "15116988/v1")
        docs.capture("oas-overseas.json", "/oas/docs", null, "namespace" to "15145372/v1")
        api.capture("overseas-page1.json", OVERSEAS, key, JSON, "page" to "1", "perPage" to "1000")
        api.capture("university-page1.json", UNIVERSITY, key, JSON, "page" to "1", "perPage" to "1000")
        api.capture("university-page2.json", UNIVERSITY, key, JSON, "page" to "2", "perPage" to "1000")
        api.capture("high-school-page1.json", HIGH_SCHOOL, key, JSON, "page" to "1", "perPage" to "1000")
        api.capture(
            "error-unregistered-key.json",
            UNIVERSITY,
            "unregistered-key",
            JSON,
            "page" to "1",
            "perPage" to "1",
        )
    }

    private companion object {
        // Latest monthly files on 2026-12-13; the source itself discovers newer ones from the OpenAPI document.
        const val UNIVERSITY = "/15028252/v1/uddi:5f7d9941-264f-4e3b-be06-94e9e863a54e"
        const val HIGH_SCHOOL = "/15116988/v1/uddi:076b4404-a526-4c0b-b0be-ccd6124a5527"
        const val OVERSEAS = "/15145372/v1/uddi:0c929cdc-0327-4385-8b2a-85353d9f2069"
        val JSON = "returnType" to "JSON"
    }
}
