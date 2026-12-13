package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.global.common.text.Contacts
import tools.jackson.databind.json.JsonMapper

// The evidence source is the part of the body the model actually saw, minus sections that only restate structured
// source values (venue, listed region, agencies, dates): quotes from those would pass off a source value as text.
data class BuiltInput(
    val text: String,
    val truncated: Boolean,
    val evidenceSource: String,
)

// The model sees public announcement fields only. The body goes last so a cut drops its tail, not the header.
object AnalysisInputs {
    private const val NOT_STATED = "명시 없음"
    private const val SCHEMA_VERSION = "schemaVersion"
    private const val BODY_HEADER = "\n\n[본문]\n"
    private val SECTION_BREAK = Regex("\n\n(?=\\[[^\\]\n]{1,40}]\n)")
    private val RESTATED = setOf("지역", "행사 유형", "행사 기간", "접수 기간", "주관 기관", "수행 기관", "소관 기관", "지원 지역")

    fun build(
        input: ProfileInput,
        maxChars: Int,
        json: JsonMapper,
    ): BuiltInput {
        val full =
            listOf(
                "제목" to input.title,
                "기관" to (input.organization ?: NOT_STATED),
                "출처" to input.source.sourceName,
                "접수 기간" to period(input),
                "출처 구조화 필드" to Contacts.redact(hints(input, json)),
                "본문" to Contacts.redact(input.bodyText.trim()).ifEmpty { NOT_STATED },
            ).joinToString("\n\n") { (label, value) -> "[$label]\n$value" }
        val truncated = full.length > maxChars
        val text = if (truncated) full.take(maxChars) else full
        // An empty body is shown as "not stated", which is no evidence of anything.
        val body =
            text.indexOf(BODY_HEADER).let {
                if (it < 0 || input.bodyText.isBlank()) "" else text.substring(it + BODY_HEADER.length)
            }
        return BuiltInput(text, truncated, withoutRestated(body))
    }

    private fun withoutRestated(body: String): String =
        body
            .split(SECTION_BREAK)
            .filterNot { section -> section.substringBefore('\n').removeSurrounding("[", "]") in RESTATED }
            .joinToString("\n\n")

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
}
