package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.ProfileInput
import tools.jackson.databind.json.JsonMapper

data class BuiltInput(
    val text: String,
    val truncated: Boolean,
)

// The model sees public announcement fields only. The body goes last so a cut drops its tail, not the header.
object AnalysisInputs {
    private const val NOT_STATED = "명시 없음"

    fun build(
        input: ProfileInput,
        maxChars: Int,
        json: JsonMapper,
    ): BuiltInput {
        val text =
            listOf(
                "제목" to input.title,
                "기관" to (input.organization ?: NOT_STATED),
                "출처" to input.source.sourceName,
                "접수 기간" to period(input),
                "출처 구조화 필드" to hints(input, json),
                "본문" to input.bodyText.trim().ifEmpty { NOT_STATED },
            ).joinToString("\n\n") { (label, value) -> "[$label]\n$value" }
        return if (text.length > maxChars) BuiltInput(text.take(maxChars), true) else BuiltInput(text, false)
    }

    private fun period(input: ProfileInput): String =
        when {
            input.rolling -> "상시 모집"
            input.applyStartDate == null && input.applyEndDate == null -> NOT_STATED
            else -> "${input.applyStartDate ?: ""} ~ ${input.applyEndDate ?: ""}".trim()
        }

    private fun hints(
        input: ProfileInput,
        json: JsonMapper,
    ): String =
        input.sourceHints
            .filterKeys { it != SCHEMA_VERSION }
            .mapNotNull { (key, value) -> value(value, json)?.let { "$key: $it" } }
            .joinToString("\n")
            .ifEmpty { NOT_STATED }

    private fun value(
        raw: Any?,
        json: JsonMapper,
    ): String? =
        when (raw) {
            null -> {
                null
            }

            is String -> {
                raw.trim().ifEmpty { null }
            }

            is List<*> -> {
                raw
                    .filterNotNull()
                    .joinToString(
                        ", ",
                    ) { it as? String ?: json.writeValueAsString(it) }
                    .ifEmpty { null }
            }

            else -> {
                json.writeValueAsString(raw)
            }
        }

    private const val SCHEMA_VERSION = "schemaVersion"
}
