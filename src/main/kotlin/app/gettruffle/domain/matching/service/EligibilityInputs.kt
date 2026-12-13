package app.gettruffle.domain.matching.service

import app.gettruffle.domain.analysis.dto.AnalyzedConditions
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.EligibilityResult
import app.gettruffle.domain.eligibility.dto.EvaluationFlags
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import app.gettruffle.domain.eligibility.service.Eligibility
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.json.JsonMapper

// Turns an announcement, its common-format copy and its analysis into the engine's input.
@Component
class EligibilityInputs(
    private val json: JsonMapper,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun evaluate(
        candidate: MatchingCandidate,
        analyzed: AnalyzedConditions?,
        profile: ApplicantProfile,
    ): EligibilityResult {
        // A source whose AI output is switched off (D16) is judged from source fields alone.
        val text = analyzed?.takeUnless { candidate.summaryHidden }
        val flags =
            EvaluationFlags(
                textIncomplete = text?.truncated == true || candidate.source in OVERVIEW_SOURCES,
                textOutdated = text != null && text.contentHash != candidate.contentHash,
                organizationOnly =
                    text?.organizationOnly == true || candidate.applicantType == ApplicantType.ORGANIZATION,
                studentOnly =
                    candidate.kind == AnnouncementKind.SCHOLARSHIP || candidate.source == Source.KOSAF_SCHOLARSHIP,
            )
        return Eligibility.evaluate(text?.conditions, sourceConditions(candidate), profile, flags)
    }

    private fun sourceConditions(candidate: MatchingCandidate): ExtractedConditions? {
        val stored = candidate.sourceConditions ?: return null
        return try {
            json.readValue(stored, ExtractedConditions::class.java)
        } catch (failure: JacksonException) {
            log.warn(
                "Profile conditions unreadable: announcementId={} error={}",
                candidate.id,
                failure.javaClass.simpleName,
            )
            null
        }
    }

    private companion object {
        // Their bodies are overviews with the details in attachments, so silence about a condition proves nothing.
        val OVERVIEW_SOURCES = setOf(Source.BIZINFO, Source.BIZINFO_EVENT)
    }
}
