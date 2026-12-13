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
import org.springframework.web.client.RestClient
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Gov24SourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `목록·상세·지원조건을 페이지마다 받아 서비스ID로 합친다`() {
        PAGES.forEach { (operation, path) ->
            server
                .expect(
                    requestTo(
                        allOf(
                            startsWith("$BASE_URL${operation.path}?"),
                            containsString("serviceKey=a%2Bb%2Fc%3D&"),
                            containsString("returnType=JSON"),
                            containsString("&page=1&perPage=300"),
                        ),
                    ),
                ).andRespond(json(path))
            server
                .expect(
                    requestTo(allOf(startsWith("$BASE_URL${operation.path}?"), containsString("&page=2&perPage=300"))),
                ).andRespond(json("gov24/service-list-empty.json"))
        }

        val batch = source().fetch()

        server.verify()
        assertEquals(32, batch.drafts.size)
        assertEquals(emptyList(), batch.rejectedIds)
        assertEquals(6, batch.apiCalls)
    }

    @Test
    fun `데이터셋 권한이 없는 키는 재시도하지 않는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(startsWith("$BASE_URL/gov24/v3/serviceList?")))
            .andRespond(json("gov24/error-not-subscribed.json", status = 401))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Gov24 HTTP 401 code -401", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `등록되지 않은 키도 바로 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(startsWith("$BASE_URL/gov24/v3/serviceList?")))
            .andRespond(json("gov24/error-unregistered-key.json", status = 401))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("Gov24 HTTP 401 code -4", failure.message)
    }

    @Test
    fun `서버 오류는 재시도하고 호출 수를 남긴다`() {
        server.expect(requestTo(startsWith("$BASE_URL/gov24/v3/serviceList?"))).andRespond(withServerError())
        server
            .expect(requestTo(startsWith("$BASE_URL/gov24/v3/serviceList?")))
            .andRespond(json("gov24/error-not-subscribed.json", status = 401))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals(2, failure.apiCalls)
    }

    @Test
    fun `JSON이 아니거나 데이터 배열이 없으면 실패다`() {
        val html = assertFailsWith<SourceFetchException> { Gov24Response.parse(TEST_JSON, 502, "<html></html>") }
        assertEquals("Gov24 response is not JSON", html.message)
        assertTrue(html.retryable)

        val empty = assertFailsWith<SourceFetchException> { Gov24Response.parse(TEST_JSON, 200, """{"page":1}""") }
        assertEquals("Gov24 response has no data array", empty.message)
        assertFalse(empty.retryable)
    }

    private fun json(
        path: String,
        status: Int = 200,
    ) = withStatus(HttpStatus.valueOf(status))
        .contentType(MediaType.APPLICATION_JSON)
        .body(fixture(path))

    private fun source(): Gov24Source {
        val settings = IngestionProperties.SourceSettings(true, BASE_URL, API_KEY, 300)
        val properties =
            IngestionProperties(
                enabled = false,
                retryDelay = Duration.ofMillis(1),
                sources = IngestionProperties.Sources(settings, settings, settings, settings),
            )
        return Gov24Source(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://api.odcloud.kr/api"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
        val PAGES =
            listOf(
                Gov24Operation.SERVICES to "gov24/service-list-page1.json",
                Gov24Operation.DETAILS to "gov24/service-detail-page1.json",
                Gov24Operation.CONDITIONS to "gov24/support-conditions-page1.json",
            )
    }
}
