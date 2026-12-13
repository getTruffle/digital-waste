package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.analysis.client.LanguageModel
import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.service.AnalysisCall
import app.gettruffle.domain.analysis.service.AnalysisPrompts
import app.gettruffle.support.TEST_JSON
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.time.Clock

// Scores the analysis on the golden set with the provider in EVAL_PROVIDER and the prompt in EVAL_PROMPT_VERSION, and
// writes a report under build/eval. Real providers cost money: run only with the owner's approval (07).
@Tag("eval")
class AnalysisEvalTest {
    private val log = LoggerFactory.getLogger(javaClass)

    @Test
    fun `골든셋으로 분석 정확도를 재고 보고서를 남긴다`() {
        val provider = System.getenv("EVAL_PROVIDER") ?: StubLanguageModel.PROVIDER
        val version = System.getenv("EVAL_PROMPT_VERSION") ?: AnalysisProperties().promptVersion
        val properties = AnalysisProperties(promptVersion = version, model = AnalysisProperties.Model(provider))
        val call =
            AnalysisCall(
                model(provider),
                AnalysisPrompts(properties, TEST_JSON),
                properties,
                TEST_JSON,
                Clock.systemUTC(),
            )

        val entries = GoldenSet.load().filter { it.expected != null }
        val scores = entries.map { GoldenScore.score(it, call.run(it.input, version)) }

        val report = Path.of("build/eval/analysis-$version-$provider.md")
        Files.createDirectories(report.parent)
        Files.writeString(report, GoldenScore.report(scores, version, provider))
        log.info("Golden-set report written: {}", report.toAbsolutePath())
    }

    // Each real provider is added here once D1 settles it, reading its key from the environment.
    private fun model(provider: String): LanguageModel =
        when (provider) {
            StubLanguageModel.PROVIDER -> StubLanguageModel()
            else -> error("analysis provider '$provider' is not implemented yet (D1)")
        }
}
