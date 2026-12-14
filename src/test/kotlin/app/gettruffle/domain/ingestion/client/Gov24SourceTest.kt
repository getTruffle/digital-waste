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
import tools.jackson.databind.node.ObjectNode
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
                            containsString("&page=1&perPage=150"),
                        ),
                    ),
                ).andRespond(body(cut(path, 0, PAGE)))
            expectPage(operation, 2, cut(path, PAGE, TOTAL))
        }

        val batch = source().fetch()

        server.verify()
        assertEquals(32, batch.drafts.size)
        assertEquals(emptyList(), batch.rejectedIds)
        assertEquals(6, batch.apiCalls)
    }

    @Test
    fun `지원조건 목록이 덜 오면 기존 공고를 덮어쓰지 않도록 실행 전체가 실패한다`() {
        PAGES.forEach { (operation, path) ->
            expectPage(operation, 1, cut(path, 0, PAGE))
            expectPage(
                operation,
                2,
                if (operation ==
                    Gov24Operation.CONDITIONS
                ) {
                    cut(path, 0, 0)
                } else {
                    cut(path, PAGE, TOTAL)
                },
            )
        }

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        server.verify()
        assertEquals("Gov24 CONDITIONS returned 150 of 300", failure.message)
        assertFalse(failure.retryable)
        assertEquals(6, failure.apiCalls)
    }

    @Test
    fun `목록끼리 서비스ID가 맞지 않으면 실패한다`() {
        PAGES.forEach { (operation, path) ->
            expectPage(operation, 1, cut(path, 0, PAGE))
            expectPage(
                operation,
                2,
                if (operation ==
                    Gov24Operation.DETAILS
                ) {
                    cut(path, 0, PAGE)
                } else {
                    cut(path, PAGE, TOTAL)
                },
            )
        }

        val failure = assertFailsWith<SourceFetchException> { source().fetch() }

        assertEquals("Gov24 lists do not match: 150 services lack details or conditions", failure.message)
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
    ) = body(fixture(path), status)

    private fun body(
        content: String,
        status: Int = 200,
    ) = withStatus(HttpStatus.valueOf(status))
        .contentType(MediaType.APPLICATION_JSON)
        .body(content)

    private fun expectPage(
        operation: Gov24Operation,
        page: Int,
        content: String,
    ) {
        server
            .expect(requestTo(allOf(startsWith("$BASE_URL${operation.path}?"), containsString("&page=$page&"))))
            .andRespond(body(content))
    }

    // The captured first page (300 services, total 10,873) is re-cut into pages whose total matches what they hold,
    // so a run can see a complete set.
    private fun cut(
        path: String,
        from: Int,
        to: Int,
    ): String {
        val root = TEST_JSON.readTree(fixture(path)) as ObjectNode
        val items = root.path("data").toList().subList(from, to)
        root.put("totalCount", TOTAL)
        root.put("currentCount", items.size)
        root.set("data", TEST_JSON.createArrayNode().addAll(items))
        return root.toString()
    }

    private fun source(): Gov24Source {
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
        return Gov24Source(builder.build(), settings, IngestionClients.retryTemplate(properties), TEST_JSON)
    }

    private companion object {
        const val BASE_URL = "https://api.odcloud.kr/api"

        // Characters that break when a key is encoded twice or not at all.
        const val API_KEY = "a+b/c="
        const val PAGE = 150
        const val TOTAL = 300
        val PAGES =
            listOf(
                Gov24Operation.SERVICES to "gov24/service-list-page1.json",
                Gov24Operation.DETAILS to "gov24/service-detail-page1.json",
                Gov24Operation.CONDITIONS to "gov24/support-conditions-page1.json",
            )
    }
}
