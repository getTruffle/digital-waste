package app.gettruffle.domain.analysis.dto

import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.eligibility.dto.ExtractedConditions
import com.fasterxml.jackson.annotation.JsonValue
import java.time.LocalDate

enum class AnalysisStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class AnalysisFailureReason {
    MODEL_ERROR,
    MODEL_BUSY,
    MODEL_UNAVAILABLE,

    // Given back during an outage (server errors on every call of a run); costs no attempt.
    MODEL_OUTAGE,
    INVALID_OUTPUT,
    LEASE_EXPIRED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Facts the summary lines are rendered from; null when the announcement does not state them.
data class AnalysisSummary(
    val target: String?,
    val benefit: String?,
    val deadline: LocalDate?,
    val documents: List<String>,
)

// What kind of announcement it is: whether applying means new borrowing (null when unclear) and who files it.
data class AnalysisAttributes(
    val newLoan: Boolean?,
    val newLoanEvidence: String?,
    val applicantType: ApplicantType,
    // False for a government-internal project, an information service or an advertisement; null before v8.
    val applicable: Boolean? = null,
) {
    companion object {
        val UNKNOWN = AnalysisAttributes(newLoan = null, newLoanEvidence = null, applicantType = ApplicantType.UNKNOWN)
    }
}

data class AnalysisOutput(
    val summary: AnalysisSummary,
    val attributes: AnalysisAttributes,
    val conditions: ExtractedConditions,
)

// evidenceCheckVersion: the EvidenceCheck version that checked the conditions; missing on analyses before it was kept.
data class AnalysisFlags(
    val truncated: Boolean = false,
    val evidenceFailures: List<String> = emptyList(),
    val summaryFailures: List<String> = emptyList(),
    val deadlineMismatch: Boolean = false,
    val evidenceCheckVersion: Int? = null,
)

data class AnalysisRun(
    val enqueued: Int,
    val claimed: Int,
    val succeeded: Int,
    val retried: Int,
    val failed: Int,
    val limited: Boolean,
)

// The conditions of the analysis whose summary is also shown: contentHash tells whether it describes the current
// text or an earlier one still being re-analysed.
data class AnalyzedConditions(
    val contentHash: String,
    val conditions: ExtractedConditions,
    val truncated: Boolean,
    val organizationOnly: Boolean,
    val applicable: Boolean = true,
    // An extra condition was dropped because its quote is not in the body.
    val othersDropped: Boolean = false,
)
