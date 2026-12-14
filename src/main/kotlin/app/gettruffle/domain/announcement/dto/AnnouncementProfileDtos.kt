package app.gettruffle.domain.announcement.dto

import com.fasterxml.jackson.annotation.JsonCreator
import com.fasterxml.jackson.annotation.JsonValue
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

enum class AnnouncementKind {
    SUPPORT_PROGRAM,
    EVENT,
    SCHOLARSHIP,
    PUBLIC_SERVICE,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

enum class ApplicantType {
    INDIVIDUAL,
    ORGANIZATION,
    BOTH,
    UNKNOWN,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// EVENT_BASED: no registration deadline was given, so the event's last day closes it.
enum class PeriodType {
    DATED,
    ROLLING,
    UNDATED,
    EVENT_BASED,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Who a source's structured fields say the announcement is for, beyond what the member profile can confirm: a school
// level or an employment status. Matching turns each into a "check needed" reason.
enum class Audience(
    val label: String,
) {
    SCHOOL("학력·재학 조건"),
    EMPLOYMENT("취업 상태 조건"),
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        fun parse(raw: String): Audience? = entries.firstOrNull { it.json() == raw.trim() }
    }
}

// DATASET: the source has no page per announcement and the link opens the dataset it came from.
enum class LinkKind {
    ANNOUNCEMENT,
    DATASET,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Where something takes place, never who may apply: the area an announcement is listed for, an event venue, or
// where the delivering agency sits.
enum class PlaceBasis {
    COVERAGE,
    VENUE,
    AGENCY,
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        @JsonCreator
        @JvmStatic
        fun of(value: String): PlaceBasis = valueOf(value.uppercase())
    }
}

enum class SectionKey {
    PURPOSE,
    TARGET,
    EXCLUSION,
    SELECTION,
    BENEFIT,
    HOW_TO_APPLY,
    PERIOD,
    DOCUMENTS,
    OTHER,
    ;

    @JsonValue
    fun json(): String = name.lowercase()

    companion object {
        @JsonCreator
        @JvmStatic
        fun of(value: String): SectionKey = valueOf(value.uppercase())
    }
}

// The region is a province name from the eligibility vocabulary (or "nationwide"), kept as text so this domain does
// not depend on eligibility.
data class Place(
    val region: String,
    val basis: PlaceBasis,
) {
    companion object {
        const val NATIONWIDE = "nationwide"
    }
}

data class Section(
    val key: SectionKey,
    val label: String,
    val text: String,
)

// Where the next batch of announcements awaiting a copy starts, in first-seen order.
data class ProfileCursor(
    val firstSeenAt: Instant,
    val id: UUID,
) {
    companion object {
        val START = ProfileCursor(Instant.EPOCH, UUID(0, 0))
    }
}

data class ProfileBatch(
    val inputs: List<ProfileInput>,
    val next: ProfileCursor?,
)

// Announcements still without a current copy some time after their content last changed.
data class ProfileBacklog(
    val count: Long,
    val oldestChangedAt: Instant?,
    val sampleIds: List<UUID>,
)

// The original public fields analysis reads to build a profile or an LLM analysis.
data class ProfileInput(
    val id: UUID,
    val source: Source,
    val title: String,
    val organization: String?,
    val category: String?,
    val applyStartDate: LocalDate?,
    val applyEndDate: LocalDate?,
    val rolling: Boolean,
    val bodyText: String,
    val sourceHints: Map<String, Any?>,
    val contentHash: String,
)

// The common-format copy analysis builds from the original. Interest fields use the eligibility vocabulary's JSON
// names and conditions follow its ExtractedConditions shape; both are stored as given. Regions are the region filter
// keys: the places that say where an announcement is open, empty when nothing does.
data class ProfileDraft(
    val kind: AnnouncementKind,
    val applicantType: ApplicantType,
    val periodType: PeriodType,
    val linkKind: LinkKind,
    val loan: Boolean,
    val interestFields: List<String>,
    val places: List<Place>,
    val regions: List<String>,
    val conditions: Map<String, Any?>,
    val sections: List<Section>,
    val audience: List<String> = emptyList(),
    // False for a government-internal project (infrastructure, statistics, promotion) that nobody applies for.
    val applicable: Boolean = true,
)

// Public list filters on the common-format copy: values within one filter are alternatives, filters combine. Interest
// fields and the region use the eligibility vocabulary's JSON names.
data class AnnouncementFilter(
    val kinds: Set<AnnouncementKind> = emptySet(),
    val interestFields: Set<String> = emptySet(),
    val region: String? = null,
)

// Truffle's own classification only. The sectioned body text stays internal (analysis input): the original is given
// as a link, never republished.
data class AnnouncementProfileResponse(
    val kind: AnnouncementKind,
    val applicantType: ApplicantType,
    val interestFields: List<String>,
    val places: List<Place>,
    val periodType: PeriodType,
    val linkKind: LinkKind,
    val loan: Boolean,
)

// An AI summary as analysis hands it over: facts lifted from the body and checked against it, plus whether applying
// means new borrowing (null when unclear).
data class ProvidedSummary(
    val target: String?,
    val benefit: String?,
    val documents: List<String>,
    val newLoan: Boolean?,
)

// NOT_ANALYZED covers no analysis yet, a failed one, a stub run and closed announcements that are not analysed; HIDDEN
// is a source whose summaries are switched off.
enum class AiSummaryStatus {
    READY,
    NOT_ANALYZED,
    HIDDEN,
    ;

    @JsonValue
    fun json(): String = name.lowercase()
}

// Truffle's summary, kept apart from the source fields. A null line means the announcement does not state it; the
// client renders the labels.
data class AiSummaryResponse(
    val status: AiSummaryStatus,
    val target: String?,
    val benefit: String?,
    val documents: List<String>,
    val notice: String?,
)
