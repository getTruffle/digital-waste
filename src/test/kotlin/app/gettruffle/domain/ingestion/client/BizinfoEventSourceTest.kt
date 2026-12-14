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
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class BizinfoEventSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `서비스키를 한 번만 인코딩하고 한 페이지가 다 차지 않으면 멈춘다`() {
        server
            .expect(
                ExpectedCount.once(),
                requestTo(
                    allOf(
                        containsString("/eventService?"),
                        containsString("serviceKey=a%2Bb%2Fc%3D&"),
                        containsString("dataType=json"),
                        containsString("&pageNo=1&numOfRows=1000"),
                    ),
                ),
            ).andRespond(withSuccess(fixture("bizinfo-event/events-page1.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(73, batch.drafts.size)
        assertEquals(1, batch.apiCalls)
    }

    @Test
    fun `결과 없음 코드는 빈 페이지로 받는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(fixture("bizinfo-event/events-past-last-page.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        assertEquals(0, batch.drafts.size)
    }

    @Test
    fun `등록되지 않은 키는 403 게이트웨이 오류로 바로 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/eventService?")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("bizinfo-event/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Bizinfo event gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `서버 오류는 재시도한다`() {
        server.expect(requestTo(containsString("/eventService?"))).andRespond(withServerError())
        server
            .expect(requestTo(containsString("/eventService?")))
            .andRespond(withSuccess(fixture("bizinfo-event/events-page1.json"), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(73, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    @Test
    fun `JSON이 아닌 정상 응답은 실패다`() {
        val failure = assertFailsWith<SourceFetchException> { BizinfoEventResponse.parse(TEST_JSON, 200, "<html>") }

        assertEquals("Bizinfo event response is not JSON", failure.message)
    }

    private fun source(): BizinfoEventSource {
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
        return BizinfoEventSource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B554618/bizinfo"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
