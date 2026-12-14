package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SubsidySourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `올해와 내년을 오늘부터 사흘 전까지 수정일로 조회해 범위 안 공고만 돌려준다`() {
        listOf("2026", "2027").forEach { year ->
            listOf("20261118", "20261117", "20261116").forEach { day ->
                val body =
                    if (year == "2026" && day == "20261118") {
                        "subsidy/updated-20261118.json"
                    } else {
                        "subsidy/updated-20261210-next-year.json"
                    }
                server
                    .expect(
                        requestTo(
                            allOf(
                                containsString("/T_OPD_ASBS_PBNS_UNITY?"),
                                containsString("serviceKey=a%2Bb%2Fc%3D&"),
                                containsString("resultType=JSON"),
                                containsString("bsnsyear=$year"),
                                containsString("pblanc_updt_dt=$day"),
                            ),
                        ),
                    ).andRespond(withSuccess(fixture(body), MediaType.APPLICATION_JSON))
            }
        }

        val batch = source().fetch()

        server.verify()
        assertEquals(2, batch.drafts.size)
        assertEquals(6, batch.apiCalls)
    }

    @Test
    fun `증분 출처로 표시된다`() {
        assertTrue(source().incremental)
    }

    @Test
    fun `등록되지 않은 키는 403 게이트웨이 오류로 바로 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/T_OPD_ASBS_PBNS_UNITY?")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("subsidy/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Subsidy gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `서버 오류는 재시도하고 호출 수를 남긴다`() {
        server.expect(requestTo(containsString("pblanc_updt_dt=20261118"))).andRespond(withServerError())
        server
            .expect(requestTo(containsString("pblanc_updt_dt=20261118")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("subsidy/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals(2, failure.apiCalls)
    }

    @Test
    fun `값을 감싼 CDATA를 벗기고 JSON이 아니면 실패다`() {
        val page = SubsidyResponse.parse(TEST_JSON, 200, fixture("subsidy/updated-20261118.json"))
        assertTrue(
            page.items.none { item ->
                item.properties().any { (_, v) -> v.asString("").startsWith("<![CDATA[") }
            },
        )

        val failure = assertFailsWith<SourceFetchException> { SubsidyResponse.parse(TEST_JSON, 200, "<html>") }
        assertEquals("Subsidy response is not JSON", failure.message)
    }

    private fun source(): SubsidySource {
        val settings = IngestionProperties.SourceSettings(true, BASE_URL, API_KEY, 1000)
        val properties =
            IngestionProperties(
                enabled = false,
                retryDelay = Duration.ofMillis(1),
                sources =
                    IngestionProperties.Sources(
                        settings,
                        settings,
                        settings,
                        settings,
                        settings,
                        settings,
                        settings,
                        settings,
                    ),
            )
        return SubsidySource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON, CLOCK)
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/1051000/MoefOpenAPI2025"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="

        // 2026-11-18 01:00 in Seoul.
        val CLOCK: Clock = Clock.fixed(Instant.parse("2026-11-17T16:00:00Z"), ZoneOffset.UTC)
    }
}
