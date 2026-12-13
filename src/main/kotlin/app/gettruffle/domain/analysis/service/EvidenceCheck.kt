package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions

data class EvidenceResult(
    val conditions: ExtractedConditions,
    val failures: List<String>,
)

// A SPECIFIED condition stands only on evidence found word for word (whitespace aside) in what the model was given.
// Otherwise it becomes AMBIGUOUS with its values dropped; other conditions without verified evidence are removed.
object EvidenceCheck {
    private val WHITESPACE = Regex("\\s+")

    fun apply(
        conditions: ExtractedConditions,
        source: String,
    ): EvidenceResult {
        val text = normalize(source)
        val failures = mutableListOf<String>()

        fun found(evidence: String?) = evidence != null && normalize(evidence).let { it.isNotEmpty() && it in text }

        val age =
            conditions.age?.let {
                if (it.status != ConditionStatus.SPECIFIED || found(it.evidence)) {
                    it
                } else {
                    failures += "age"
                    it.copy(status = ConditionStatus.AMBIGUOUS, minAge = null, maxAge = null, evidence = null)
                }
            }
        val region =
            conditions.region?.let {
                if (it.status != ConditionStatus.SPECIFIED || found(it.evidence)) {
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
        return EvidenceResult(ExtractedConditions(age, region, stage, others), failures)
    }

    private fun normalize(text: String) = WHITESPACE.replace(text, " ").trim()
}
