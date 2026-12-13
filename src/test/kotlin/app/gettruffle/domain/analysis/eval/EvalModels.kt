package app.gettruffle.domain.analysis.eval

import app.gettruffle.domain.analysis.client.ClaudeLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.support.LocalSecrets

// Provider settings for eval runs. The key comes from the environment or, locally, from the git-ignored env file the
// local profile reads; it is never printed.
object EvalModels {
    fun settings(provider: String): AnalysisProperties.Model =
        if (provider == ClaudeLanguageModel.PROVIDER) {
            AnalysisProperties.Model(provider, anthropic())
        } else {
            AnalysisProperties.Model(provider)
        }

    fun anthropic(): AnalysisProperties.Anthropic {
        val defaults = AnalysisProperties.Anthropic()
        return AnalysisProperties.Anthropic(
            apiKey = System.getenv(KEY) ?: LocalSecrets.require(KEY),
            model = System.getenv("EVAL_MODEL") ?: defaults.model,
            effort = System.getenv("EVAL_EFFORT"),
        )
    }

    fun label(model: AnalysisProperties.Model): String =
        if (model.provider == ClaudeLanguageModel.PROVIDER) {
            "${model.anthropic.model}-${model.anthropic.effort ?: "default"}"
        } else {
            model.provider
        }

    private const val KEY = "ANTHROPIC_API_KEY"
}
