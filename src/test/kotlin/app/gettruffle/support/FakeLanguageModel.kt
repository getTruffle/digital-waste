package app.gettruffle.support

import app.gettruffle.domain.analysis.client.LanguageModel
import app.gettruffle.domain.analysis.client.ModelRequest
import app.gettruffle.domain.analysis.client.ModelResponse
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean

@TestConfiguration(proxyBeanMethods = false)
class FakeAnalysisConfiguration {
    @Bean
    fun fakeLanguageModel() = FakeLanguageModel()
}

// Plays the LLM in tests: records every request and answers with whatever the test sets, so no real model is called.
class FakeLanguageModel : LanguageModel {
    private val requests = mutableListOf<ModelRequest>()

    @Volatile
    var responder: (ModelRequest) -> ModelResponse = { respond(fixture("llm/valid.json")) }

    override fun complete(request: ModelRequest): ModelResponse {
        synchronized(requests) { requests += request }
        return responder(request)
    }

    fun requests(): List<ModelRequest> = synchronized(requests) { requests.toList() }

    fun reset() {
        synchronized(requests) { requests.clear() }
        responder = { respond(fixture("llm/valid.json")) }
    }

    companion object {
        const val MODEL = "fake-model"

        fun respond(text: String) = ModelResponse(text, MODEL, inputTokens = 1200, outputTokens = 300)
    }
}

// A body whose wording matches the evidence quoted in fixtures/llm/valid.json.
const val ANALYSIS_BODY =
    "[지원 대상]\n공고일 기준 만 39세 이하인 예비창업자\n(사업자 등록을 하지 않은 예비창업자)\n\n" +
        "[제외 대상]\n기준 중위소득 150% 초과 가구\n\n[지원 내용]\n최대 1억 원 사업화 자금\n\n[제출 서류]\n사업계획서, 신분증 사본" +
        "\n\n[접수 안내]\n12월 31일까지 온라인 접수"
