package app.gettruffle.domain.analysis.service

import app.gettruffle.domain.analysis.client.StubLanguageModel
import app.gettruffle.domain.analysis.config.AnalysisProperties
import app.gettruffle.domain.analysis.repository.AnnouncementAnalysisRepository
import app.gettruffle.domain.announcement.dto.ProvidedSummary
import app.gettruffle.domain.announcement.service.AnnouncementSummaryProvider
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

// Stub results and failed or pending analyses are never offered: the public response then says "not analysed yet"
// rather than "not stated in the announcement".
@Service
class AnalysisSummaries(
    private val analyses: AnnouncementAnalysisRepository,
    private val properties: AnalysisProperties,
) : AnnouncementSummaryProvider {
    @Transactional(readOnly = true)
    override fun summaries(announcementIds: Collection<UUID>): Map<UUID, ProvidedSummary> {
        if (announcementIds.isEmpty()) return emptyMap()
        return analyses
            .findLatestSucceeded(announcementIds, StubLanguageModel.MODEL, properties.promptVersion)
            .mapNotNull { analysis ->
                val summary = analysis.summary ?: return@mapNotNull null
                analysis.announcementId to
                    ProvidedSummary(
                        target = summary["target"] as? String,
                        benefit = summary["benefit"] as? String,
                        documents = (summary["documents"] as? List<*>).orEmpty().filterIsInstance<String>(),
                        newLoan = summary["newLoan"] as? Boolean,
                    )
            }.toMap()
    }
}
