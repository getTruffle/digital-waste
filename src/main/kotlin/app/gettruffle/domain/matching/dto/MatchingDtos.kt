package app.gettruffle.domain.matching.dto

import app.gettruffle.domain.announcement.dto.AnnouncementSummaryResponse
import app.gettruffle.domain.eligibility.dto.ConditionReason
import app.gettruffle.domain.eligibility.dto.OtherCondition
import app.gettruffle.domain.eligibility.dto.Verdict
import java.time.Instant

// The announcement part carries attribution, notices and the AI summary exactly like the public list.
data class FeedItemResponse(
    val announcement: AnnouncementSummaryResponse,
    val verdict: Verdict,
    val additionalCheckCount: Int,
    val interestMatch: Boolean,
)

data class VerdictDetailResponse(
    val announcement: AnnouncementSummaryResponse,
    val verdict: Verdict,
    val reasons: List<ConditionReason>,
    val additionalChecks: List<OtherCondition>,
    val additionalCheckCount: Int,
    val engineVersion: Int,
)

data class BookmarkResponse(
    val announcement: AnnouncementSummaryResponse,
    val savedAt: Instant,
)
