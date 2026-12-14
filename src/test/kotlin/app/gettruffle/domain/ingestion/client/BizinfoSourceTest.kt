package app.gettruffle.domain.ingestion.client

import app.gettruffle.domain.ingestion.config.IngestionProperties
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import org.hamcrest.Matchers.allOf
import org.hamcrest.Matchers.containsString
import org.junit.jupiter.api.Test
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.test.web.client.ExpectedCount
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.SocketTimeoutException
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BizinfoSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `서비스키를 한 번만 인코딩하고 페이지마다 1000건씩 받아 총 건수에 닿으면 멈춘다`() {
        server
            .expect(
                requestTo(
                    allOf(
                        containsString("/pblancBsnsService?"),
                        containsString("serviceKey=a%2Bb%2Fc%3D&"),
                        containsString("dataType=json"),
                        containsString("&pageNo=1&numOfRows=1000"),
                    ),
                ),
            ).andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(fixture("bizinfo/announcements-all.json"), MediaType.APPLICATION_JSON))
        server
            .expect(requestTo(containsString("&pageNo=2&numOfRows=1000")))
            .andRespond(withSuccess(fixture("bizinfo/announcements-all-page2.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(1056, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    @Test
    fun `결과 없음 코드는 빈 페이지로 받는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(fixture("bizinfo/announcements-past-last-page.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(0, batch.fetched)
        assertEquals(1, batch.apiCalls)
    }

    @Test
    fun `인증 오류는 재시도하지 않는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("bizinfo/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Bizinfo gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `HTTP 200이어도 XML 오류 봉투가 오면 실패다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(fixture("bizinfo/error-unregistered-key.xml"), MediaType.APPLICATION_XML))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("Bizinfo gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
    }

    @Test
    fun `응답 헤더의 결과 코드가 정상이 아니면 실패이고 일시 오류만 재시도한다`() {
        server
            .expect(ExpectedCount.times(4), requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(header("99", "UNKNOWN_ERROR"), MediaType.APPLICATION_JSON))

        val transient = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Bizinfo result 99 UNKNOWN_ERROR", transient.message)
        assertEquals(4, transient.apiCalls)

        server.reset()
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(header("10", "INVALID_REQUEST_PARAMETER_ERROR"), MediaType.APPLICATION_JSON))

        val permanent = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertFalse(permanent.retryable)
    }

    @Test
    fun `서버 오류와 네트워크 오류는 재시도한다`() {
        server.expect(requestTo(containsString("&pageNo=1&"))).andRespond(withServerError())
        server
            .expect(
                requestTo(containsString("&pageNo=1&")),
            ).andRespond(withException(SocketTimeoutException("Read timed out")))
        server
            .expect(requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(onlyPage("bizinfo/announcements-page1.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(3, batch.apiCalls)
        assertEquals(20, batch.drafts.size)
    }

    @Test
    fun `전체 건수가 남았으면 짧은 페이지에서 멈추지 않는다`() {
        server
            .expect(requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(fixture("bizinfo/announcements-page1.json"), MediaType.APPLICATION_JSON))
        server
            .expect(requestTo(containsString("&pageNo=2&")))
            .andRespond(withSuccess(fixture("bizinfo/announcements-all-page2.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(2, batch.apiCalls)
        assertEquals(20 + 56, batch.fetched)
    }

    @Test
    fun `한 건만 있는 페이지는 객체로 와도 읽는다`() {
        val single =
            fixture("bizinfo/announcements-page1.json").let { body ->
                val root = TEST_JSON.readTree(body)
                val first =
                    root
                        .path("response")
                        .path("body")
                        .path("items")
                        .path("item")[0]
                """{"response":{"header":{"resultCode":"00","resultMsg":"NORMAL_SERVICE"},""" +
                    """"body":{"items":{"item":$first},"numOfRows":1,"pageNo":1,"totalCount":1}}}"""
            }
        server
            .expect(
                requestTo(containsString("&pageNo=1&")),
            ).andRespond(withSuccess(single, MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        assertEquals(1, batch.drafts.size)
    }

    @Test
    fun `키가 없거나 꺼져 있으면 설정되지 않은 출처다`() {
        assertTrue(source().configured)
        assertFalse(source(apiKey = "").configured)
    }

    private fun header(
        code: String,
        message: String,
    ) = """{"response":{"header":{"resultCode":"$code","resultMsg":"$message"},"body":{"items":{},"totalCount":0}}}"""

    // A stored first page whose total says nothing more is left.
    private fun onlyPage(path: String): String =
        fixture(path).replace(Regex("\"totalCount\":\\d+"), "\"totalCount\":20")

    private fun source(
        pageSize: Int = 1000,
        apiKey: String = API_KEY,
    ): BizinfoSource {
        val settings = IngestionProperties.SourceSettings(true, BASE_URL, apiKey, pageSize)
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
        return BizinfoSource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/1421000/bizinfo"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
