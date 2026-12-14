package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.dto.AnalyzedConditions
import app.gettruffle.domain.analysis.entity.AnnouncementAnalysis
import app.gettruffle.domain.analysis.repository.AnnouncementAnalysisRepository
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

// The same analysis the public summary comes from (real model, succeeded, current text or one being re-analysed), so a
// verdict never rests on conditions from a run whose summary was withdrawn.
@Service
class AnalysisConditions(
    private val analyses: AnnouncementAnalysisRepository,
    private val properties: AnalysisProperties,
    private val json: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @Transactional(readOnly = true)
    fun current(announcementIds: Collection<UUID>): Map<UUID, AnalyzedConditions> {
        if (announcementIds.isEmpty()) return emptyMap()
        return analyses
            .findLatestSucceeded(announcementIds, StubLanguageModel.MODEL, properties.promptVersion)
            .mapNotNull { analysis -> read(analysis)?.let { analysis.announcementId to it } }
            .toMap()
    }

    // An unreadable row counts as "not analysed" for that announcement instead of failing the whole feed.
    private fun read(analysis: AnnouncementAnalysis): AnalyzedConditions? {
        val stored = analysis.conditions ?: return null
        val conditions =
            try {
                json.convertValue(stored, ExtractedConditions::class.java)
            } catch (failure: JacksonException) {
                log.warn(
                    "Analysis conditions unreadable: analysisId={} error={}",
                    analysis.id,
                    failure.javaClass.simpleName,
                )
                return null
            }
        return AnalyzedConditions(
            contentHash = analysis.contentHash,
            conditions = conditions,
            // Unknown counts as cut: a cut body read as complete would turn silence into "no limit".
            truncated = analysis.flags["truncated"] != false,
            organizationOnly = analysis.summary?.get("applicantType") == ApplicantType.ORGANIZATION.json(),
            applicable = analysis.summary?.get("applicable") != false,
            othersDropped = dropped((analysis.flags["evidenceFailures"] as? List<*>).orEmpty().map { "$it" }),
        )
    }

    // A dropped extra condition counts unless marked as of no core kind; marks from before kinds count.
    private fun dropped(failures: List<String>): Boolean =
        failures.any { DROPPED.matches(it) && "$it.${EvidenceCheck.MINOR}" !in failures }

    private companion object {
        // EvidenceCheck's mark for an extra condition removed whole, not one that only lost its quote.
        val DROPPED = Regex("others\\[\\d+]")
    }
}
