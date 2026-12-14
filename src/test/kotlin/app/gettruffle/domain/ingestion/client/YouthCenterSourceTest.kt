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
import kotlin.test.assertTrue

class YouthCenterSourceTest {
    private val builder = RestClient.builder().baseUrl(BASE_URL)
    private val server = MockRestServiceServer.bindTo(builder).build()

    @Test
    fun `인증키를 한 번만 인코딩하고 페이지를 넘겨 총 건수에 닿으면 멈추며 마감 정책은 받지 않는다`() {
        server
            .expect(
                requestTo(
                    allOf(
                        containsString("/go/ythip/getPlcy?"),
                        containsString("apiKeyNm=a%2Bb%2Fc%3D&"),
                        containsString("pageType=1&rtnType=json&pageNum=1&pageSize=5"),
                    ),
                ),
            ).andRespond(withSuccess(cut(0, 5, total = 10), MediaType.APPLICATION_JSON))
        server
            .expect(requestTo(containsString("&pageNum=2&pageSize=5")))
            .andRespond(withSuccess(cut(5, 10, total = 10), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        // The captured page holds two closed policies (0057003), one in each half.
        assertEquals(8, batch.drafts.size)
        assertEquals(emptyList(), batch.rejectedIds)
        assertEquals(2, batch.apiCalls)
        assertTrue(
            batch.drafts.none {
                it.externalId == "20261126005400214896" ||
                    it.externalId == "20261123005400214891"
            },
        )
        // Their ids still come back, to close a policy stored while it was open.
        assertEquals(listOf("20261126005400214896", "20261123005400214891").sorted(), batch.closedIds.sorted())
    }

    @Test
    fun `마지막 페이지를 넘긴 빈 목록은 빈 결과다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("&pageNum=1&")))
            .andRespond(
                withSuccess(fixture("youth-center/policies-past-last-page.json"), MediaType.APPLICATION_JSON),
            )

        assertEquals(0, source().fetch().drafts.size)
    }

    @Test
    fun `잘못된 인증키는 403 오류 코드만 남기고 재시도하지 않는다`() {
        server
            .expect(ExpectedCount.once(), requestTo(containsString("/go/ythip/getPlcy?")))
            .andRespond(
                withStatus(HttpStatus.FORBIDDEN)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(fixture("youth-center/error-unregistered-key.json")),
            )

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("YouthCenter error e001 (HTTP 403)", failure.message)
        assertFalse(failure.retryable)
        assertEquals(1, failure.apiCalls)
    }

    @Test
    fun `서버 오류는 재시도한다`() {
        server.expect(requestTo(containsString("&pageNum=1&"))).andRespond(withServerError())
        server
            .expect(requestTo(containsString("&pageNum=1&")))
            .andRespond(withSuccess(cut(0, 5, total = 5), MediaType.APPLICATION_JSON))

        val batch = source().fetch()

        server.verify()
        assertEquals(4, batch.drafts.size)
        assertEquals(2, batch.apiCalls)
    }

    // The captured page (10 policies, total 4,000) is re-cut into pages whose total matches what they hold.
    private fun cut(
        from: Int,
        to: Int,
        total: Int,
    ): String {
        val root = TEST_JSON.readTree(fixture("youth-center/policies-page1.json")) as ObjectNode
        val result = root.path("result") as ObjectNode
        val items = result.path("youthPolicyList").toList().subList(from, to)
        (result.path("pagging") as ObjectNode).put("totCount", total)
        result.set("youthPolicyList", TEST_JSON.createArrayNode().addAll(items))
        return root.toString()
    }

    private fun source(): YouthCenterSource {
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
        return YouthCenterSource(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://www.youthcenter.go.kr"
        const val PAGE = 5

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
    }
}
