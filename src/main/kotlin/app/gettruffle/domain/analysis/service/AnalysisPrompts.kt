package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.config.AnalysisProperties
import org.springframework.core.io.ClassPathResource
import org.springframework.stereotype.Component
import tools.jackson.databind.json.JsonMapper
import java.util.concurrent.ConcurrentHashMap

// The output schema version is read from the schema file, so a reply in another version's shape is rejected.
data class AnalysisPrompt(
    val system: String,
    val schema: String,
    val schemaVersion: Int,
)

// Prompt files are versioned and never edited once committed; the active one is loaded at startup so a missing
// file fails the boot instead of the first call.
@Component
class AnalysisPrompts(
    properties: AnalysisProperties,
    private val json: JsonMapper,
) {
    private val loaded = ConcurrentHashMap<String, AnalysisPrompt>()

    init {
        get(properties.promptVersion)
    }

    fun get(version: String): AnalysisPrompt = loaded.computeIfAbsent(version) { load(it) }

    private fun load(version: String): AnalysisPrompt {
        val schema = read("$DIRECTORY/$version.schema.json")
        val schemaVersion =
            json
                .readTree(schema)
                .path("properties")
                .path("schemaVersion")
                .path("const")
        check(schemaVersion.canConvertToInt()) { "analysis prompt schema has no schemaVersion const: $version" }
        return AnalysisPrompt(read("$DIRECTORY/$version.md"), schema, schemaVersion.intValue())
    }

    private fun read(path: String): String {
        val resource = ClassPathResource(path)
        check(resource.exists()) { "analysis prompt file is missing: $path" }
        return resource.inputStream.use { String(it.readAllBytes(), Charsets.UTF_8) }
    }

    private companion object {
        const val DIRECTORY = "prompts/analysis"
    }
}
