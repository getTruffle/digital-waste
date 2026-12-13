package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.analysis.client.ClaudeLanguageModel
import app.gettruffle.domain.analysis.client.ModelRequest
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.service.AnalysisInputs
import app.gettruffle.domain.analysis.service.AnalysisPrompts
import app.gettruffle.support.LiveCapture
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.http.MediaType
import org.springframework.web.client.RestClient
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.assertFalse

// Stores one real Claude answer and one real error body as fixtures for ClaudeLanguageModelTest. Runs with the eval
// task and the Claude provider only, since the answer costs a call; existing files are kept.
@Tag("eval")
class ClaudeCaptureTest {
    @Test
    fun `Claude 실제 응답과 오류 응답을 fixture로 저장한다`() {
        assumeTrue(System.getenv("EVAL_PROVIDER") == ClaudeLanguageModel.PROVIDER)
        Files.createDirectories(DIRECTORY)
        val settings = EvalModels.anthropic()
        val properties = AnalysisProperties(model = AnalysisProperties.Model(ClaudeLanguageModel.PROVIDER, settings))

        store("message.json") {
            val entry = GoldenSet.load().first { it.id == SAMPLE }
            val prompt = AnalysisPrompts(properties, TEST_JSON).get(properties.promptVersion)
            val input = AnalysisInputs.build(entry.input, properties.maxInputChars, TEST_JSON).text
            val request = ModelRequest(prompt.system, input, prompt.schema, properties.maxOutputTokens)
            val params = ClaudeLanguageModel(properties, TEST_JSON).params(request)
            ClaudeLanguageModel.client(settings).messages().withRawResponse().create(params).use {
                String(it.body().readAllBytes(), Charsets.UTF_8)
            }
        }
        // Without a key the API answers before any model runs, so the error body is real and free.
        store("error-unauthorized.json") {
            RestClient
                .create()
                .post()
                .uri("https://api.anthropic.com/v1/messages")
                .header("anthropic-version", "2023-06-01")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{}")
                .exchange { _, response -> String(response.body.readAllBytes(), Charsets.UTF_8) }
        }
    }

    private fun store(
        name: String,
        body: () -> String,
    ) {
        val file = DIRECTORY.resolve(name)
        if (Files.exists(file)) return
        val text = LiveCapture.mask(body())
        assertFalse(text.contains(EvalModels.anthropic().apiKey), "$name echoes the API key; refusing to store it")
        Files.writeString(file, text)
    }

    private companion object {
        val DIRECTORY: Path = Path.of("src/test/resources/fixtures/anthropic")
        const val SAMPLE = "k_startup-177113"
    }
}
