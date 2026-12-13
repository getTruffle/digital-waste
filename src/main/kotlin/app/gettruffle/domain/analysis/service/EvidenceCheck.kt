package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.StartupStage

data class EvidenceResult(
    val output: AnalysisOutput,
    val failures: List<String>,
)

// A SPECIFIED condition stands only on evidence found word for word (whitespace aside) in the body the model saw,
// long enough to mean something and carrying the values it supports: the age numbers, every province it names, the
// business-age boundary. Evidence that reads as a preference rather than a limit does not count either. Otherwise
// the condition becomes AMBIGUOUS with its values dropped. Other conditions and a "new loan" call without evidence go.
object EvidenceCheck {
    private val WHITESPACE = Regex("\\s+")
    private const val MIN_CHARS = 5

    // A preference, extra points or a conditional route is not a limit; the words are read just past the quote too.
    private val PREFERENCE = Regex("우대|가점|가산|우선|조건부")
    private const val TRAILING_CHARS = 30
    private const val PRE_FOUNDING_WORD = "예비"
    private const val UNDER = "미만"
    private const val OVER = "초과"

    // Business-age bounds per stage. A closed range ("within 3 years") is pinned by the upper bound of its highest
    // stage; an open one ("1 year or more", reaching the last stage) by the lower bound of its lowest founded stage.
    private val UPPER_BOUND =
        mapOf(
            StartupStage.UNDER_1_YEAR to 1,
            StartupStage.YEARS_1_TO_3 to 3,
            StartupStage.YEARS_3_TO_7 to 7,
        )
    private val LOWER_BOUND =
        mapOf(
            StartupStage.YEARS_1_TO_3 to 1,
            StartupStage.YEARS_3_TO_7 to 3,
            StartupStage.OVER_7_YEARS to 7,
        )

    fun apply(
        output: AnalysisOutput,
        source: String,
    ): EvidenceResult {
        val text = normalize(source)
        val failures = mutableListOf<String>()

        // A quote naming a contact person or number is never shown, so it cannot back a condition either.
        fun found(evidence: String?) =
            evidence != null &&
                !SummaryCheck.mentionsContact(evidence) &&
                normalize(evidence).let { it.length >= MIN_CHARS && it in text }

        // Found, and not a preference: the quote and the words right after it carry none of the preference words.
        fun limit(evidence: String?): Boolean {
            if (!found(evidence)) return false
            val quote = normalize(evidence.orEmpty())
            val start = text.indexOf(quote)
            val around = text.substring(start, minOf(text.length, start + quote.length + TRAILING_CHARS))
            return !PREFERENCE.containsMatchIn(around)
        }

        val conditions = output.conditions
        val age =
            conditions.age?.let {
                val evidence = it.evidence.orEmpty()
                val backed =
                    limit(it.evidence) && listOfNotNull(it.minAge, it.maxAge).all { n -> ageNumber(evidence, n) }
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "age"
                    it.copy(status = ConditionStatus.AMBIGUOUS, minAge = null, maxAge = null, evidence = null)
                }
            }
        val region =
            conditions.region?.let {
                val evidence = it.evidence.orEmpty()
                val named = Region.entries.filter { region -> region.mentionedIn(evidence) }.toSet()
                // Every listed province is named, and no named province is left out.
                val backed = limit(it.evidence) && named == it.regions.toSet()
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
                val evidence = it.evidence.orEmpty()
                val preFoundingMissed = PRE_FOUNDING_WORD in evidence && StartupStage.PRE_FOUNDING !in it.allowed
                val founded = it.allowed.filter { stage -> stage != StartupStage.PRE_FOUNDING }
                val boundary =
                    if (StartupStage.OVER_7_YEARS in founded) {
                        founded.minByOrNull { stage -> stage.ordinal }?.let { stage -> LOWER_BOUND[stage] }
                    } else {
                        founded.mapNotNull { stage -> UPPER_BOUND[stage] }.maxOrNull()
                    }
                val backed =
                    limit(it.evidence) && !preFoundingMissed && (boundary == null || number(evidence, boundary))
                if (it.status != ConditionStatus.SPECIFIED || backed) {
                    it
                } else {
                    failures += "stage"
                    it.copy(status = ConditionStatus.AMBIGUOUS, allowed = emptyList(), evidence = null)
                }
            }
        // A real quote that names a contact keeps its condition (it still counts) but loses the quote.
        val others =
            conditions.others
                .filterIndexed { index, other ->
                    val quoted =
                        other.evidence != null && normalize(other.evidence).let { it.length >= MIN_CHARS && it in text }
                    quoted.also { if (!it) failures += "others[$index]" }
                }.mapIndexed { index, other ->
                    if (SummaryCheck.mentionsContact(other.evidence.orEmpty())) {
                        failures += "others[$index].evidence"
                        other.copy(evidence = null)
                    } else {
                        other
                    }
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

    // "Under 40" is written as maxAge 39 and "over 18" as minAge 19, so the neighbouring number counts with that word.
    private fun ageNumber(
        evidence: String,
        value: Int,
    ) = number(evidence, value) ||
        (UNDER in evidence && number(evidence, value + 1)) ||
        (OVER in evidence && number(evidence, value - 1))

    private fun number(
        evidence: String,
        value: Int,
    ) = Regex("(?<!\\d)$value(?!\\d)").containsMatchIn(evidence)

    private fun normalize(text: String) = WHITESPACE.replace(text, " ").trim()
}
