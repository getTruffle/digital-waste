package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.hamcrest.Matchers.startsWith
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
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class ScholarshipSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `명세에서 최신 월 파일을 찾아 대학생·고등학생을 1000건씩 받는다`() {
        expectSpec("15028252/v1", "scholarship/oas-university.json")
        server
            .expect(
                requestTo(
                    allOf(
                        startsWith("$BASE_URL/15028252/v1/uddi:5f7d9941-264f-4e3b-be06-94e9e863a54e?"),
                        containsString("serviceKey=a%2Bb%2Fc%3D&"),
                        containsString("returnType=JSON"),
                        containsString("&page=1&perPage=1000"),
                    ),
                ),
            ).andRespond(json("scholarship/university-page1.json"))
        server
            .expect(
                requestTo(
                    containsString(
                        "uddi:5f7d9941-264f-4e3b-be06-94e9e863a54e?serviceKey=a%2Bb%2Fc%3D&returnType=JSON&page=2&",
                    ),
                ),
            ).andRespond(json("scholarship/university-page2.json"))
        expectSpec("15116988/v1", "scholarship/oas-high-school.json")
        server
            .expect(requestTo(containsString("/15116988/v1/uddi:076b4404-a526-4c0b-b0be-ccd6124a5527?")))
            .andRespond(json("scholarship/high-school-page1.json"))
        server
            .expect(requestTo(containsString("/15116988/v1/uddi:076b4404-a526-4c0b-b0be-ccd6124a5527?")))
            .andRespond(
                json(
                    """{"currentCount":0,"data":[],"matchCount":1228,"page":2,"perPage":1000,"totalCount":1228}""",
                    raw = true,
                ),
            )
        expectSpec("15145372/v1", "scholarship/oas-overseas.json")
        server
            .expect(requestTo(containsString("/15145372/v1/uddi:0c929cdc-0327-4385-8b2a-85353d9f2069?")))
            .andRespond(json("scholarship/overseas-page1.json"))

        val batch = source().fetch()

        server.verify()
        assertEquals(3019, batch.drafts.size)
        assertEquals(8, batch.apiCalls)
    }

    @Test
    fun `인증 오류는 재시도하지 않는다`() {
        expectSpec("15028252/v1", "scholarship/oas-university.json")
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/15028252/v1/uddi:")))
            .andRespond(
                withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("scholarship/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Scholarship HTTP 401 code -4", failure.message)
        assertFalse(failure.retryable)
        assertEquals(2, failure.apiCalls)
    }

    @Test
    fun `명세 서버 오류는 재시도한다`() {
        server.expect(requestTo(startsWith(SPEC))).andRespond(withServerError())
        expectSpec("15028252/v1", "scholarship/oas-university.json")
        server
            .expect(
                requestTo(containsString("/15028252/v1/uddi:")),
            ).andRespond(json("scholarship/error-unregistered-key.json", status = 401))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals(3, failure.apiCalls)
    }

    @Test
    fun `명세에 날짜 붙은 엔드포인트가 없으면 실패다`() {
        server.expect(requestTo(startsWith(SPEC))).andRespond(json("""{"paths":{}}""", raw = true))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("Scholarship OpenAPI document lists no dated endpoint for 15028252/v1", failure.message)
    }

    @Test
    fun `명세의 최신 경로가 예상 형태가 아니면 키를 붙여 요청하지 않고 실패한다`() {
        val document =
            """{"paths":{"/15028252/v1/uddi:5f7d9941-264f-4e3b-be06-94e9e863a54e/../../other":""" +
                """{"get":{"summary":"한국장학재단_학자금지원정보_20261201"}}}}"""
        server.expect(requestTo(startsWith(SPEC))).andRespond(json(document, raw = true))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Scholarship OpenAPI document lists an unexpected endpoint for 15028252/v1", failure.message)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `가장 최근 날짜의 파일을 고른다`() {
        val endpoint =
            ScholarshipResponse.latestEndpoint(
                TEST_JSON,
                "15116988/v1",
                fixture("scholarship/oas-high-school.json"),
            )

        assertEquals("/15116988/v1/uddi:076b4404-a526-4c0b-b0be-ccd6124a5527", endpoint)
    }

    private fun expectSpec(
        namespace: String,
        path: String,
    ) {
        server.expect(requestTo("$SPEC?namespace=$namespace")).andRespond(json(path))
    }

    private fun json(
        pathOrBody: String,
        raw: Boolean = false,
        status: Int = 200,
    ) = withStatus(HttpStatus.valueOf(status))
        .contentType(MediaType.APPLICATION_JSON)
        .body(if (raw) pathOrBody else fixture(pathOrBody))

    private fun source(): ScholarshipSource {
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
        return ScholarshipSource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://api.odcloud.kr/api"
        const val SPEC = ScholarshipSource.SPEC_URL

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
