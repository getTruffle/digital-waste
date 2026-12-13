package app.gettruffle.domain.ingestion.client

import app.gettruffle.support.LiveCapture
import app.gettruffle.support.LocalSecrets
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.nio.file.Path

// Run with ./gradlew liveTest only, after the owner approves.
@Tag("live")
class SubsidyCaptureTest {
    private val live = LiveCapture(BASE_URL, Path.of("src/test/resources/fixtures/subsidy"))

    // Days picked from a 2026 sample: 12-10 has 21 announcement rows, 10-07 and 11-18 include youth and startup ones.
    @Test
    fun `국고보조금 공모사업의 날짜별 공고 응답을 fixture로 저장한다`() {
        val key = LocalSecrets.require("DATA_GO_KR_API_KEY")

        listOf("20261210", "20261007", "20261118").forEach { day ->
            live.capture("updated-$day.json", OPERATION, key, *query("2026", day))
        }
        live.capture("updated-20261210-next-year.json", OPERATION, key, *query("2027", "20261210"))
        live.capture("error-unregistered-key.json", OPERATION, "unregistered-key", *query("2026", "20261210"))
    }

    private fun query(
        year: String,
        day: String,
    ) = arrayOf(
        "pageNo" to "1",
        "numOfRows" to "1000",
        "resultType" to "JSON",
        "bsnsyear" to year,
        "pblanc_updt_dt" to day,
    )

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/1051000/MoefOpenAPI2025"
        const val OPERATION = "/T_OPD_ASBS_PBNS_UNITY"
    }
}
