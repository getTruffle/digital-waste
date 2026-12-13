package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap

data class AnalysisPrompt(
    val system: String,
    val schema: String,
)

// Prompt files are versioned and never edited once committed; the active one is loaded at startup so a missing
// file fails the boot instead of the first call.
@Component
class AnalysisPrompts(
    properties: AnalysisProperties,
) {
    private val loaded = ConcurrentHashMap<String, AnalysisPrompt>()

    init {
        get(properties.promptVersion)
    }

    fun get(version: String): AnalysisPrompt = loaded.computeIfAbsent(version) { load(it) }

    private fun load(version: String) =
        AnalysisPrompt(read("$DIRECTORY/$version.md"), read("$DIRECTORY/$version.schema.json"))

    private fun read(path: String): String {
        val resource = ClassPathResource(path)
        check(resource.exists()) { "analysis prompt file is missing: $path" }
        return resource.inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }
    }

    private companion object {
        const val DIRECTORY = "prompts/analysis"
    }
}
