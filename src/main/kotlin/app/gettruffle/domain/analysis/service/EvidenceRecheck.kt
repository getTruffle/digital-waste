package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalysisAttributes
import app.gettruffle.domain.analysis.dto.AnalysisOutput
import app.gettruffle.domain.analysis.dto.AnalysisSummary
import app.gettruffle.domain.analysis.entity.AnnouncementAnalysis
import app.gettruffle.domain.analysis.repository.AnnouncementAnalysisRepository
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.service.AnnouncementOriginals
import app.gettruffle.domain.eligibility.dto.ConditionStatus
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.time.Clock

// Analyses checked before the evidence check last tightened are checked again against the same text, without calling
// the model. The check only turns conditions ambiguous or drops them, so a verdict it once allowed ("ineligible"
// included) now follows the stricter rules without paying for a re-analysis.
@Service
class EvidenceRecheck(
    private val analyses: AnnouncementAnalysisRepository,
    private val originals: AnnouncementOriginals,
    private val properties: AnalysisProperties,
    private val transactions: TransactionTemplate,
    private val json: JsonMapper,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun run(): Int {
        var rechecked = 0
        repeat(MAX_BATCHES) {
            val batch = analyses.findCheckedBefore(EvidenceCheck.VERSION, StubLanguageModel.MODEL, BATCH)
            if (batch.isEmpty()) return rechecked.also { done(it) }
            val inputs = originals.find(batch.map { it.announcementId }).associateBy { it.id }
            batch.forEach { analysis -> if (recheck(analysis, inputs[analysis.announcementId])) rechecked++ }
            if (batch.size < BATCH) return rechecked.also { done(it) }
        }
        return rechecked.also { done(it) }
    }

    // A row of an older text cannot be checked against it, but may still be shown while its re-analysis waits, so only
    // the contacts the current rules find are taken out of it.
    private fun recheck(
        analysis: AnnouncementAnalysis,
        input: ProfileInput?,
    ): Boolean {
        if (input == null || input.contentHash != analysis.contentHash) return contactsOnly(analysis)
        // Extra conditions stay as stored: an earlier version kept some without their quote (a contact in it), which a
        // second pass would read as unquoted and drop. Only contacts the current rules find are taken out of them.
        val checked =
            conditions(analysis)?.let { stored ->
                val result =
                    EvidenceCheck.apply(
                        AnalysisOutput(EMPTY_SUMMARY, AnalysisAttributes.UNKNOWN, stored),
                        AnalysisInputs.build(input, properties.maxInputChars, json).evidenceSource,
                    )
                result.output.conditions.copy(others = SummaryCheck.withoutContacts(stored.others)) to
                    result.failures.filterNot { it.startsWith("others") }
            }
        val conditions = checked?.first
        val failures = (analysis.flags[FAILURES] as? List<*>).orEmpty().map { "$it" } + checked?.second.orEmpty()
        val flags = analysis.flags + mapOf(FAILURES to failures.distinct(), VERSION to EvidenceCheck.VERSION)
        val updated =
            transactions.execute {
                analyses.recordRecheck(
                    analysis.id,
                    withoutContacts(analysis.summary)?.let { json.writeValueAsString(it) },
                    conditions?.let { json.writeValueAsString(it) } ?: analysis.conditions?.let {
                        json.writeValueAsString(it)
                    },
                    json.writeValueAsString(flags),
                    clock.instant(),
                )
            }
        return updated == 1
    }

    private fun contactsOnly(analysis: AnnouncementAnalysis): Boolean {
        val conditions = conditions(analysis)?.let(::withoutContacts)
        val flags = analysis.flags + mapOf(VERSION to EvidenceCheck.VERSION)
        val updated =
            transactions.execute {
                analyses.recordRecheck(
                    analysis.id,
                    withoutContacts(analysis.summary)?.let { json.writeValueAsString(it) },
                    conditions?.let { json.writeValueAsString(it) }
                        ?: analysis.conditions?.let { json.writeValueAsString(it) },
                    json.writeValueAsString(flags),
                    clock.instant(),
                )
            }
        return updated == 1
    }

    // A stated condition whose quote names a contact turns ambiguous, as the evidence check would make it.
    private fun withoutContacts(conditions: ExtractedConditions): ExtractedConditions {
        fun named(evidence: String?) = evidence != null && SummaryCheck.mentionsContact(evidence)
        return conditions.copy(
            age =
                conditions.age?.let {
                    if (it.status == ConditionStatus.SPECIFIED && named(it.evidence)) {
                        it.copy(status = ConditionStatus.AMBIGUOUS, minAge = null, maxAge = null, evidence = null)
                    } else {
                        it
                    }
                },
            region =
                conditions.region?.let {
                    if (it.status == ConditionStatus.SPECIFIED && named(it.evidence)) {
                        it.copy(status = ConditionStatus.AMBIGUOUS, regions = emptyList(), evidence = null)
                    } else {
                        it
                    }
                },
            stage =
                conditions.stage?.let {
                    if (it.status == ConditionStatus.SPECIFIED && named(it.evidence)) {
                        it.copy(status = ConditionStatus.AMBIGUOUS, allowed = emptyList(), evidence = null)
                    } else {
                        it
                    }
                },
            others = SummaryCheck.withoutContacts(conditions.others),
        )
    }

    // Summary lines and documents stored before the contact rules last widened; one that names a contact now reads as
    // "not in the summary", like a line the check drops.
    private fun withoutContacts(summary: Map<String, Any?>?): Map<String, Any?>? =
        summary?.mapValues { (key, value) ->
            when {
                key in LINES && value is String && SummaryCheck.mentionsContact(value) -> {
                    null
                }

                key == DOCUMENTS && value is List<*> &&
                    value.any {
                        it is String &&
                            SummaryCheck.mentionsContact(
                                it,
                            )
                    }
                -> {
                    emptyList<String>()
                }

                else -> {
                    value
                }
            }
        }

    // Unreadable conditions are only marked as checked; the verdict already treats them as not analysed.
    private fun conditions(analysis: AnnouncementAnalysis): ExtractedConditions? =
        try {
            analysis.conditions?.let { json.convertValue(it, ExtractedConditions::class.java) }
        } catch (failure: JacksonException) {
            log.warn(
                "Analysis conditions unreadable: analysisId={} error={}",
                analysis.id,
                failure.javaClass.simpleName,
            )
            null
        }

    private fun done(rechecked: Int) {
        if (rechecked > 0) log.info("Analyses checked again: count={} version={}", rechecked, EvidenceCheck.VERSION)
    }

    private companion object {
        const val BATCH = 200
        const val MAX_BATCHES = 100
        const val FAILURES = "evidenceFailures"
        const val VERSION = "evidenceCheckVersion"
        const val DOCUMENTS = "documents"
        val LINES = setOf("target", "benefit", "newLoanEvidence")
        val EMPTY_SUMMARY = AnalysisSummary(target = null, benefit = null, deadline = null, documents = emptyList())
    }
}
