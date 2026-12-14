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

class KStartupSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `서비스키는 한 번만 인코딩하고 모집 중 필터와 페이지 크기를 붙여 요청한다`() {
        server
            .expect(
                requestTo(
                    allOf(
                        containsString("/getAnnouncementInformation02?"),
                        containsString("serviceKey=a%2Bb%2Fc%3D&"),
                        containsString("returnType=json"),
                        containsString("&page=1&perPage=500&"),
                        containsString("cond%5Brcrt_prgs_yn::EQ%5D=Y"),
                    ),
                ),
            ).andExpect(method(HttpMethod.GET))
            .andRespond(withSuccess(fixture("kstartup/announcements-open-all.json"), MediaType.APPLICATION_JSON))

        val batch = source(pageSize = 500).fetch()

        server.verify()
        assertEquals(132, batch.drafts.size)
        assertEquals(1, batch.apiCalls)
    }

    @Test
    fun `결과 수에 닿을 때까지 다음 페이지를 받고 빈 페이지에서 멈춘다`() {
        server
            .expect(requestTo(containsString("&page=1&perPage=20&")))
            .andRespond(withSuccess(fixture("kstartup/announcements-open.json"), MediaType.APPLICATION_JSON))
        server
            .expect(requestTo(containsString("&page=2&perPage=20&")))
            .andRespond(withSuccess(fixture("kstartup/announcements-past-last-page.json"), MediaType.APPLICATION_JSON))

        val batch = source(pageSize = 20).fetch()

        server.verify()
        assertEquals(20, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    @Test
    fun `서버 오류는 재시도하고 성공하면 이어 간다`() {
        server.expect(requestTo(containsString("&page=1&"))).andRespond(withServerError())
        server
            .expect(requestTo(containsString("&page=1&")))
            .andRespond(withSuccess(fixture("kstartup/announcements-open-all.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(132, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    @Test
    fun `네트워크 오류는 세 번까지 재시도하고 끝내 실패하면 서비스키 없는 메시지로 알린다`() {
        server
            .expect(ExpectedCount.times(4), requestTo(containsString("&page=1&")))
            .andRespond(withException(SocketTimeoutException("Read timed out")))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals(4, failure.apiCalls)
        assertTrue(failure.retryable)
        assertFalse(failure.message.orEmpty().contains(API_KEY))
        assertFalse(failure.message.orEmpty().contains("serviceKey"))
    }

    @Test
    fun `인증 오류는 재시도하지 않는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&page=1&")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("kstartup/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("K-Startup gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `HTTP 200이어도 XML 오류 봉투가 오면 실패다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&page=1&")))
            .andRespond(withSuccess(fixture("kstartup/error-unregistered-key.xml"), MediaType.APPLICATION_XML))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("K-Startup gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
    }

    @Test
    fun `키가 빠진 요청의 오류도 재시도 없이 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&page=1&")))
            .andRespond(
                withStatus(HttpStatus.UNAUTHORIZED)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("kstartup/error-missing-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("K-Startup gateway error 20 SERVICE_KEY_IS_NULL", failure.message)
        assertFalse(failure.retryable)
    }

    @Test
    fun `JSON이 아닌 정상 응답은 재시도 없이 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&page=1&")))
            .andRespond(withSuccess("<html>점검 중</html>", MediaType.TEXT_HTML))

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("K-Startup response is not JSON", failure.message)
    }

    @Test
    fun `정규화할 수 없는 항목은 건너뛰고 외부 id만 남긴다`() {
        val broken =
            fixture("kstartup/announcements-open-all.json")
                .replaceFirst(""""pbanc_rcpt_end_dt":"20261216"""", """"pbanc_rcpt_end_dt":"20261399"""")
        server.expect(requestTo(containsString("&page=1&"))).andRespond(withSuccess(broken, MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        assertEquals(1, batch.rejectedIds.size)
        assertEquals(131, batch.drafts.size)
        assertEquals(132, batch.fetched)
    }

    @Test
    fun `키가 없거나 꺼져 있으면 설정되지 않은 출처다`() {
        assertTrue(source().configured)
        assertFalse(source(apiKey = " ").configured)
        assertFalse(KStartupSource(builder.build(), settings(enabled = false), retry(), TEST_JSON).configured)
    }

    private fun source(
        pageSize: Int = 500,
        apiKey: String = API_KEY,
    ) = KStartupSource(builder.build(), settings(pageSize = pageSize, apiKey = apiKey), retry(), TEST_JSON)

    private fun settings(
        enabled: Boolean = true,
        pageSize: Int = 500,
        apiKey: String = API_KEY,
    ) = IngestionProperties.SourceSettings(enabled, BASE_URL, apiKey, pageSize)

    private fun retry() =
        IngestionClients.retryTemplate(
            IngestionProperties(
                enabled = false,
                retryDelay = Duration.ofMillis(1),
                sources =
                    IngestionProperties.Sources(
                        settings(),
                        settings(),
                        settings(),
                        settings(),
                        settings(),
                        settings(),
                        settings(),
                        settings(),
                    ),
            ),
        )

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B552735/kisedKstartupService02"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
