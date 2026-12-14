package app.gettruffle.domain.announcement.dto

import app.gettruffle.global.legal.Notices
import com.fasterxml.jackson.annotation.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class AnnouncementStatus {
    UPCOMING,
    OPEN,
    CLOSED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        // Rolling or undated periods stay open; the end date is inclusive.
        // A closure the source reported outranks the dates (a rolling programme closes without one).
        fun of(
            applyStartDate: LocalDate?,
            applyEndDate: LocalDate?,
            today: LocalDate,
            closedOn: LocalDate?,
        ): AnnouncementStatus =
            when {
                closedOn != null -> CLOSED
                applyStartDate != null && today < applyStartDate -> UPCOMING
                applyEndDate != null && today > applyEndDate -> CLOSED
                else -> OPEN
            }
    }
}

data class Attribution(
    val sourceName: String,
    val licenseNotice: String,
    val originalUrl: String,
)

data class AnnouncementSummaryResponse(
    val id: UUID,
    val source: Source,
    val title: String,
    val organization: String?,
    val category: String?,
    val applyStartDate: LocalDate?,
    val applyEndDate: LocalDate?,
    val rolling: Boolean,
    val status: AnnouncementStatus,
    val attribution: Attribution,
    val notices: Notices,
    // Null until analysis has built the common-format copy (minutes after ingestion).
    val profile: AnnouncementProfileResponse?,
    val aiSummary: AiSummaryResponse,
)

data class AnnouncementDetailResponse(
    val id: UUID,
    val source: Source,
    val title: String,
    val organization: String?,
    val category: String?,
    val applyStartDate: LocalDate?,
    val applyEndDate: LocalDate?,
    val rolling: Boolean,
    val status: AnnouncementStatus,
    val updatedAt: Instant,
    val attribution: Attribution,
    val notices: Notices,
    val profile: AnnouncementProfileResponse?,
    val aiSummary: AiSummaryResponse,
)

data class SitemapEntry(
    val id: UUID,
    val updatedAt: Instant,
)

// A normalized announcement handed over by ingestion; the hash and timestamps are added on upsert.
data class AnnouncementDraft(
    val source: Source,
    val externalId: String,
    val title: String,
    val organization: String?,
    val category: String?,
    val applyStartDate: LocalDate?,
    val applyEndDate: LocalDate?,
    val rolling: Boolean,
    val originalUrl: String,
    val bodyText: String,
    val sourceHints: Map<String, Any?>,
    val rawPayload: String,
) {
    init {
        require(externalId.isNotBlank() && externalId.length <= MAX_EXTERNAL_ID) { "externalId is blank or too long" }
        require(title.isNotBlank() && title.length <= MAX_TITLE) { "title is blank or too long" }
        require((organization?.length ?: 0) <= MAX_ORGANIZATION) { "organization is too long" }
        require((category?.length ?: 0) <= MAX_CATEGORY) { "category is too long" }
        require(source.isOfficialUrl(originalUrl)) { "originalUrl is not on the official host of $source" }
        require(applyStartDate == null || applyEndDate == null || applyStartDate <= applyEndDate) {
            "apply period ends before it starts"
        }
        require(!rolling || applyEndDate == null) { "a rolling announcement has no end date" }
    }

    // Keeps announcement text out of logs and assertion messages.
    override fun toString() = "AnnouncementDraft(source=$source, externalId=$externalId)"

    companion object {
        const val MAX_EXTERNAL_ID = 100
        const val MAX_TITLE = 500
        const val MAX_ORGANIZATION = 200
        const val MAX_CATEGORY = 50
        const val MAX_URL = 2000
    }
}

enum class UpsertOutcome {
    CREATED,
    UPDATED,
    UNCHANGED,
}

// Native projection for judging: only what the eligibility input needs, with the copy's source conditions as JSON
// text instead of the whole document (sections included), since every open announcement is read per feed request.
interface MatchingRow {
    fun getId(): UUID

    fun getSource(): String

    fun getTitle(): String

    fun getApplyEndDate(): LocalDate?

    fun getContentHash(): String

    fun getKind(): String?

    fun getApplicantType(): String?

    fun getInterestFields(): String?

    fun getRegions(): String?

    fun getAudience(): String?

    fun getConditions(): String?

    fun getApplicable(): Boolean?

    fun getExternalId(): String
}

// One announcement as matching sees it. Profile-derived values are null until the common-format copy exists.
// summaryHidden: the source's AI output must not be shown (D16), so its analysis is not used for verdicts either.
data class MatchingCandidate(
    val id: UUID,
    val source: Source,
    val title: String,
    val applyEndDate: LocalDate?,
    val contentHash: String,
    val kind: AnnouncementKind?,
    val applicantType: ApplicantType?,
    val interestFields: List<String>,
    val sourceConditions: String?,
    val summaryHidden: Boolean,
    // Region filter keys of the common-format copy; empty when the copy states none.
    val regions: List<String> = emptyList(),
    val audience: Set<Audience> = emptySet(),
    val applicable: Boolean = true,
    val externalId: String = "",
)
