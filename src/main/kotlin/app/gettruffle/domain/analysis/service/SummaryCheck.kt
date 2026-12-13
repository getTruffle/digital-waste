package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisSummary

data class SummaryResult(
    val summary: AnalysisSummary,
    val failures: List<String>,
)

// The summary is the model's own wording, so only what can be traced back is kept: every amount or count in the
// target and benefit lines must appear in the body with its unit, and every document name must appear as written.
// A line that fails is dropped (shown as "not stated") rather than shown with a figure the announcement never gave.
object SummaryCheck {
    private val IGNORED = Regex("[\\s,]")
    private val NUMBER = Regex("(\\d+(?:\\.\\d+)?)\\s*(천만|백만|억|만|천|원|%|퍼센트|명|개|년|개월|세|회)?")

    fun apply(
        summary: AnalysisSummary,
        source: String,
    ): SummaryResult {
        val text = compact(source)
        val failures = mutableListOf<String>()

        fun traced(
            line: String?,
            name: String,
        ): String? {
            if (line == null) return null
            val ok =
                NUMBER.findAll(compact(line)).all { match ->
                    val (digits, unit) = match.destructured
                    "$digits$unit" in text
                }
            return if (ok) line else null.also { failures += name }
        }

        val target = traced(summary.target, "target")
        val benefit = traced(summary.benefit, "benefit")
        val documents =
            summary.documents.filterIndexed { index, document ->
                val found = compact(document).let { it.isNotEmpty() && it in text }
                if (!found) failures += "documents[$index]"
                found
            }
        return SummaryResult(summary.copy(target = target, benefit = benefit, documents = documents), failures)
    }

    private fun compact(text: String) = IGNORED.replace(text, "")
}
