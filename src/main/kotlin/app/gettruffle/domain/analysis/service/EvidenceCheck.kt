package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions

data class EvidenceResult(
    val output: AnalysisOutput,
    val failures: List<String>,
)

// A SPECIFIED condition stands only on evidence found word for word (whitespace aside) in the body the model saw,
// long enough to mean something and carrying the values it supports: the age numbers, the province names. Otherwise
// it becomes AMBIGUOUS with its values dropped. Other conditions and a "new loan" call without such evidence go.
object EvidenceCheck {
    private val WHITESPACE = Regex("\\s+")
    private const val MIN_CHARS = 5

    fun apply(
        output: AnalysisOutput,
        source: String,
    ): EvidenceResult {
        val text = normalize(source)
        val failures = mutableListOf<String>()

        fun found(evidence: String?) =
            evidence != null && normalize(evidence).let { it.length >= MIN_CHARS && it in text }

        val conditions = output.conditions
        val age =
            conditions.age?.let {
                val numbers = listOfNotNull(it.minAge, it.maxAge)
                val backed =
                    found(it.evidence) &&
                        numbers.all { n -> Regex("(?<!\\d)$n(?!\\d)").containsMatchIn(it.evidence.orEmpty()) }
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "age"
                    it.copy(status = ConditionStatus.AMBIGUOUS, minAge = null, maxAge = null, evidence = null)
                }
            }
        val region =
            conditions.region?.let {
                val backed =
                    found(it.evidence) && it.regions.all { region -> region.mentionedIn(it.evidence.orEmpty()) }
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "region"
                    it.copy(
                        status = ConditionStatus.AMBIGUOUS,
                        regions = emptyList(),
                        subRegionOnly = false,
                        evidence = null,
                    )
                }
            }
        val stage =
            conditions.stage?.let {
                if (it.status != ConditionStatus.SPECIFIED || found(it.evidence)) {
                    it
                } else {
                    failures += "stage"
                    it.copy(status = ConditionStatus.AMBIGUOUS, allowed = emptyList(), evidence = null)
                }
            }
        val others =
            conditions.others.filterIndexed { index, other ->
                found(other.evidence).also { if (!it) failures += "others[$index]" }
            }
        val attributes =
            output.attributes.let {
                if (it.newLoan != true || found(it.newLoanEvidence)) {
                    it
                } else {
                    failures += "newLoan"
                    it.copy(newLoan = null, newLoanEvidence = null)
                }
            }
        return EvidenceResult(
            output.copy(attributes = attributes, conditions = ExtractedConditions(age, region, stage, others)),
            failures,
        )
    }

    private fun normalize(text: String) = WHITESPACE.replace(text, " ").trim()
}
