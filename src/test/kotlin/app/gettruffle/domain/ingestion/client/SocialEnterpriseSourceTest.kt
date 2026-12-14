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
import tools.jackson.databind.node.ObjectNode
import java.time.Duration
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class SocialEnterpriseSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `서비스키를 한 번만 인코딩하고 페이지를 넘겨 총 건수에 닿으면 멈춘다`() {
        server
            .expect(
                requestTo(
                    allOf(
                        containsString("/pmPbancList?"),
                        containsString("serviceKey=a%2Bb%2Fc%3D&"),
                        containsString("&pageNo=1&numOfRows=30"),
                    ),
                ),
            ).andRespond(withSuccess(cut(0, 30), MediaType.APPLICATION_JSON))
        server
            .expect(requestTo(containsString("&pageNo=2&numOfRows=30")))
            .andRespond(withSuccess(cut(30, 60), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(60, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    @Test
    fun `결과 없음 코드는 빈 페이지로 받는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNo=1&")))
            .andRespond(
                withSuccess(fixture("social-enterprise/announcements-past-last-page.json"), MediaType.APPLICATION_JSON),
            )

        assertEquals(0, source().fetch().drafts.size)
    }

    @Test
    fun `페이지 크기 제한을 넘기면 결과 코드만 남기고 재시도하지 않는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/pmPbancList?")))
            .andRespond(
                withSuccess(fixture("social-enterprise/error-rows-over-limit.json"), MediaType.APPLICATION_JSON),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Social enterprise result 10", failure.message)
        assertFalse(failure.retryable)
    }

    @Test
    fun `등록되지 않은 키는 403 게이트웨이 오류로 바로 실패한다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/pmPbancList?")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("social-enterprise/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("Social enterprise gateway error 30 SERVICE_KEY_IS_NOT_REGISTERED_ERROR", failure.message)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `서버 오류는 재시도한다`() {
        server.expect(requestTo(containsString("&pageNo=1&"))).andRespond(withServerError())
        server
            .expect(requestTo(containsString("&pageNo=1&")))
            .andRespond(withSuccess(cut(0, 20, total = 20), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(20, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    // The captured page (60 items, total 1,356) is re-cut into pages whose total matches what they hold.
    private fun cut(
        from: Int,
        to: Int,
        total: Int = 60,
    ): String {
        val root = TEST_JSON.readTree(fixture("social-enterprise/announcements-page1.json")) as ObjectNode
        val body = root.path("response").path("body") as ObjectNode
        val items =
            body
                .path("items")
                .path("item")
                .toList()
                .subList(from, to)
        body.put("totalCount", total)
        (body.path("items") as ObjectNode).set("item", TEST_JSON.createArrayNode().addAll(items))
        return root.toString()
    }

    private fun source(): SocialEnterpriseSource {
        val settings = IngestionProperties.SourceSettings(true, BASE_URL, API_KEY, PAGE)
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
        return SocialEnterpriseSource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://apis.data.go.kr/B552745/pmPbancService"
        const val PAGE = 30

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
