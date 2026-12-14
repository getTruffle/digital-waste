package app.gettruffle.domain.analysis.client

import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.support.TEST_JSON
import app.gettruffle.support.fixture
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

// Runs the real SDK against a local server that answers with stored Claude responses, so no test reaches the API.
class ClaudeLanguageModelTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private var status = 200
    private var body = fixture("anthropic/message.json")
    private var received: JsonNode? = null

    init {
        server.createContext("/v1/messages") { exchange ->
            received = TEST_JSON.readTree(exchange.requestBody.readAllBytes())
            val bytes = body.toByteArray()
            exchange.responseHeaders.add("content-type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    private val settings = AnalysisProperties.Anthropic(apiKey = "test-key", model = "claude-haiku-5-5", effort = "low")
    private val model =
        ClaudeLanguageModel(
            AnalysisProperties(model = AnalysisProperties.Model(ClaudeLanguageModel.PROVIDER, settings)),
            TEST_JSON,
            AnthropicOkHttpClient
                .builder()
                .apiKey("test-key")
                .baseUrl("http://127.0.0.1:${server.address.port}")
                .maxRetries(0)
                .build(),
        )

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `답의 JSON 텍스트와 모델, 캐시를 포함한 입력 토큰과 출력 토큰을 돌려준다`() {
        val stored = TEST_JSON.readTree(body)

        val response = model.complete(request())

        val usage = stored.path("usage")
        val input =
            usage.path("input_tokens").asInt() + usage.path("cache_creation_input_tokens").asInt() +
                usage.path("cache_read_input_tokens").asInt()
        assertEquals(stored.path("model").asString(), response.model)
        assertEquals(input, response.inputTokens)
        assertEquals(usage.path("output_tokens").asInt(), response.outputTokens)
        assertTrue(TEST_JSON.readTree(response.text).has("summary"))
    }

    @Test
    fun `시스템 프롬프트는 캐시하고 스키마는 구조화 출력으로 보내되 API가 받지 않는 제약만 뺀다`() {
        model.complete(request())

        val sent = checkNotNull(received)
        assertEquals("claude-haiku-5-5", sent.path("model").asString())
        assertEquals(8_000, sent.path("max_tokens").asInt())
        assertEquals(
            "ephemeral",
            sent
                .path("system")
                .path(0)
                .path("cache_control")
                .path("type")
                .asString(),
        )
        assertEquals(
            "공고 본문",
            sent
                .path("messages")
                .path(0)
                .path("content")
                .asString(),
        )
        assertEquals("low", sent.path("output_config").path("effort").asString())
        val schema = sent.path("output_config").path("format").path("schema")
        assertEquals(
            "json_schema",
            sent
                .path("output_config")
                .path("format")
                .path("type")
                .asString(),
        )
        val field = schema.path("properties").path("pattern")
        assertEquals("string", field.path("type").asString())
        assertFalse(field.has("maxLength"))
        assertFalse(schema.path("properties").path("age").has("minimum"))
        assertEquals(false, schema.path("additionalProperties").asBoolean())
    }

    @Test
    fun `잘린 답은 끝나지 않았다고 표시하고 토큰은 그대로 돌려준다`() {
        body = body.replace("\"end_turn\"", "\"max_tokens\"")

        val response = model.complete(request())

        assertFalse(response.finished)
        assertEquals("max_tokens", response.stopReason)
        assertTrue(response.outputTokens > 0)
    }

    @Test
    fun `인증 오류와 서버 오류는 상태 코드만 담은 실패가 된다`() {
        status = 401
        body = fixture("anthropic/error-unauthorized.json")

        val unauthorized = assertFailsWith<LanguageModelException> { model.complete(request()) }

        assertEquals("Claude answered 401", unauthorized.message)
        assertFalse(unauthorized.busy)
        status = 500
        val serverError = assertFailsWith<LanguageModelException> { model.complete(request()) }
        assertEquals("Claude answered 500", serverError.message)
        assertFalse(serverError.busy)
        assertFalse(serverError.unavailable)
    }

    @Test
    fun `키·결제·권한·모델 오류는 쓸 수 없음으로 표시한다`() {
        body = fixture("anthropic/error-unauthorized.json")
        listOf(401, 402, 403, 404).forEach { code ->
            status = code
            val unavailable = assertFailsWith<LanguageModelException> { model.complete(request()) }
            assertEquals("Claude answered $code", unavailable.message)
            assertTrue(unavailable.unavailable, "$code")
            assertFalse(unavailable.busy, "$code")
        }
    }

    @Test
    fun `요청 한도·과부하 응답은 바쁨으로 표시한다`() {
        body = fixture("anthropic/error-unauthorized.json")
        listOf(429, 503, 529).forEach { code ->
            status = code
            val busy = assertFailsWith<LanguageModelException> { model.complete(request()) }
            assertEquals("Claude answered $code", busy.message)
            assertTrue(busy.busy, "$code")
        }
    }

    @Test
    fun `서버 오류·요청 시간 초과·연결 실패는 일시 오류로, 바쁨·쓸 수 없음은 아니라고 표시한다`() {
        body = fixture("anthropic/error-unauthorized.json")
        listOf(408, 500, 502, 504).forEach { code ->
            status = code
            assertTrue(assertFailsWith<LanguageModelException> { model.complete(request()) }.transient, "$code")
        }
        listOf(401, 429, 529).forEach { code ->
            status = code
            assertFalse(assertFailsWith<LanguageModelException> { model.complete(request()) }.transient, "$code")
        }

        val closed = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).also { it.start() }
        val port = closed.address.port
        closed.stop(0)
        val unreachable =
            ClaudeLanguageModel(
                AnalysisProperties(model = AnalysisProperties.Model(ClaudeLanguageModel.PROVIDER, settings)),
                TEST_JSON,
                AnthropicOkHttpClient
                    .builder()
                    .apiKey("test-key")
                    .baseUrl("http://127.0.0.1:$port")
                    .maxRetries(0)
                    .build(),
            )
        val lost = assertFailsWith<LanguageModelException> { unreachable.complete(request()) }
        assertTrue(lost.transient)
        assertTrue(lost.message.orEmpty().startsWith("Claude call failed: "))
    }

    @Test
    fun `답이 오지 않아 읽기 시간을 넘기면 일시 오류다`() {
        // Holds every request open until the test is done, so the client's read timeout is what ends the call.
        val release = CountDownLatch(1)
        val slow = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        slow.createContext("/v1/messages") { exchange ->
            release.await(5, TimeUnit.SECONDS)
            exchange.close()
        }
        slow.start()
        try {
            val waiting =
                ClaudeLanguageModel(
                    AnalysisProperties(model = AnalysisProperties.Model(ClaudeLanguageModel.PROVIDER, settings)),
                    TEST_JSON,
                    AnthropicOkHttpClient
                        .builder()
                        .apiKey("test-key")
                        .baseUrl("http://127.0.0.1:${slow.address.port}")
                        .timeout(Duration.ofMillis(300))
                        .maxRetries(0)
                        .build(),
                )
            val timedOut = assertFailsWith<LanguageModelException> { waiting.complete(request()) }
            assertTrue(timedOut.transient, timedOut.message)
        } finally {
            release.countDown()
            slow.stop(0)
        }
    }

    @Test
    fun `Claude를 고르면 키가 있어야 하고 설정 문자열에 키가 드러나지 않는다`() {
        assertFailsWith<IllegalArgumentException> { AnalysisProperties.Model(ClaudeLanguageModel.PROVIDER) }
        assertFalse("test-key" in settings.toString())
        assertFailsWith<IllegalArgumentException> { AnalysisProperties.Anthropic(apiKey = "k", effort = "extreme") }
    }

    @Test
    fun `점유 유효 시간은 재시도와 대기를 포함한 호출 하나의 최대 시간보다 길어야 한다`() {
        val retrying = AnalysisProperties.Model(anthropic = AnalysisProperties.Anthropic(maxRetries = 2))

        assertFailsWith<IllegalArgumentException> {
            AnalysisProperties(
                model = retrying,
                lease = Duration.ofMinutes(7),
            )
        }
        AnalysisProperties(model = retrying, lease = Duration.ofMinutes(8))
        AnalysisProperties(concurrency = 20, lease = Duration.ofMinutes(3))
    }

    // A property named like a keyword ("pattern") must survive while real keywords go.
    private fun request() =
        ModelRequest(
            system = "공고에서 조건을 뽑는다",
            input = "공고 본문",
            outputSchema =
                """
                {"type":"object","additionalProperties":false,"required":["pattern","age"],
                 "properties":{"pattern":{"type":"string","maxLength":5},
                   "age":{"type":"integer","minimum":0,"maximum":100}}}
                """.trimIndent(),
            maxOutputTokens = 8_000,
        )
}
