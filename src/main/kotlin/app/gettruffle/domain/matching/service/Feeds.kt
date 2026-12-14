package app.gettruffle.domain.matching.service

import app.gettruffle.domain.analysis.service.AnalysisConditions
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.service.Announcements
import app.gettruffle.domain.eligibility.dto.ApplicantProfile
import app.gettruffle.domain.eligibility.dto.EligibilityResult
import app.gettruffle.domain.eligibility.dto.InterestField
import app.gettruffle.domain.eligibility.dto.Region
import app.gettruffle.domain.eligibility.dto.Verdict
import app.gettruffle.domain.matching.dto.FeedItemResponse
import app.gettruffle.domain.matching.dto.VerdictDetailResponse
import app.gettruffle.domain.user.dto.ProfileResponse
import app.gettruffle.domain.user.service.Users
import app.gettruffle.global.common.response.PageResponse
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.util.UUID

// Verdicts are computed per request and never stored (01): the profile, the announcement and its analysis can each
// change at any time, and a stored verdict would quietly go stale.
@Service
class Feeds(
    private val users: Users,
    private val announcements: Announcements,
    private val analyses: AnalysisConditions,
    private val inputs: EligibilityInputs,
) {
    private data class Judged(
        val candidate: MatchingCandidate,
        val result: EligibilityResult,
        val interestMatch: Boolean,
        val nearby: Boolean,
        val applicable: Boolean,
        // Signs it is meant for someone else (status, school level, industry, no plan to found).
        val misfit: Int,
    )

    // Every open announcement: ineligible ones last; before them, the member's interests first, then verdict, then
    // the nearest deadline (01). An unrelated "eligible" no longer buries a relevant "check needed".
    fun feed(
        userId: UUID,
        verdict: Verdict?,
        page: Int,
        size: Int,
    ): PageResponse<FeedItemResponse> {
        val member = users.profile(userId)
        val profile = member.toApplicant()
        val interests = member.interests.map { it.json() }.toSet()
        // A source rule that marks government-internal projects keeps them out; an analysis that thinks so only ranks
        // them last as a check, since its judgement is unverified.
        val candidates = announcements.openForMatching().filter { it.applicable && shown(it, interests) }
        val analyzed = analyses.current(candidates.map { it.id })
        val judged =
            candidates
                .map {
                    Judged(
                        it,
                        inputs.evaluate(it, analyzed[it.id], profile),
                        interested(it, interests),
                        nearby(it, member.region),
                        analyzed[it.id]?.applicable != false,
                        MemberFit.penalty(it, analyzed[it.id], profile),
                    )
                }.filter { verdict == null || it.result.verdict == verdict }
                .sortedWith(ORDER)
                .let(::withoutDuplicates)
        val slice = judged.drop(page * size).take(size)
        val summaries = announcements.summaries(slice.map { it.candidate.id })
        val items =
            slice.mapNotNull { item ->
                summaries[item.candidate.id]?.let {
                    FeedItemResponse(it, item.result.verdict, item.result.additionalCheckCount, item.interestMatch)
                }
            }
        val totalPages = if (judged.isEmpty()) 0 else (judged.size + size - 1) / size
        return PageResponse(items, page, size, judged.size.toLong(), totalPages)
    }

    // Any announcement, open or not, so a saved one that has closed can still explain its verdict.
    fun detail(
        userId: UUID,
        announcementId: UUID,
    ): VerdictDetailResponse {
        val member = users.profile(userId)
        val candidate = announcements.forMatching(announcementId)
        val result =
            inputs.evaluate(
                candidate,
                analyses.current(listOf(announcementId))[announcementId],
                member.toApplicant(),
            )
        return VerdictDetailResponse(
            announcement = announcements.summaries(listOf(announcementId)).getValue(announcementId),
            verdict = result.verdict,
            reasons = result.reasons,
            additionalChecks = result.additionalChecks,
            additionalCheckCount = result.additionalCheckCount,
            engineVersion = result.engineVersion,
        )
    }

    // Open where the member lives: nationwide, their own province, or no region stated. A member without a region
    // finds everything nearby.
    private fun nearby(
        candidate: MatchingCandidate,
        region: Region?,
    ): Boolean =
        region == null || candidate.regions.isEmpty() || Place.NATIONWIDE in candidate.regions ||
            region.json() in candidate.regions

    // The same title from two sources is one program when the deadlines agree or one source gives none (one portal
    // lists it as rolling); the better-placed copy stays. Different organisers in the title stay apart.
    private fun withoutDuplicates(sorted: List<Judged>): List<Judged> {
        val seen = mutableMapOf<String, MutableList<LocalDate?>>()
        return sorted.filter { item ->
            val deadlines = seen.getOrPut(SPACES.replace(item.candidate.title, "")) { mutableListOf() }
            val end = item.candidate.applyEndDate
            val duplicate = deadlines.any { it == end || it == null || end == null }
            if (!duplicate) deadlines += end
            !duplicate
        }
    }

    // Scholarships and events show only to a member who turned that interest on (owner decision 2026-12-15): for
    // founders and job seekers they filled the top of the feed. A scholarship stays when another of its fields is one
    // the member chose (a tuition loan for a member who chose loans); education does not count, since the portals tag
    // every scholarship with it. A copy whose common format is not built yet is judged by its source.
    private fun shown(
        candidate: MatchingCandidate,
        interests: Set<String>,
    ): Boolean {
        val event =
            candidate.kind == AnnouncementKind.EVENT ||
                (candidate.kind == null && candidate.source == Source.BIZINFO_EVENT)
        val scholarship =
            candidate.kind == AnnouncementKind.SCHOLARSHIP ||
                InterestField.SCHOLARSHIP.json() in candidate.interestFields ||
                (candidate.kind == null && candidate.source == Source.KOSAF_SCHOLARSHIP)
        return when {
            event -> {
                InterestField.EVENT_NETWORK.json() in interests
            }

            scholarship -> {
                InterestField.SCHOLARSHIP.json() in interests ||
                    (candidate.interestFields - SCHOLARSHIP_FIELDS).any(interests::contains)
            }

            else -> {
                true
            }
        }
    }

    // An event matches only a member who asked for events: its business field (management, export) would otherwise put
    // seminars at the top of every job seeker's and founder's feed.
    private fun interested(
        candidate: MatchingCandidate,
        interests: Set<String>,
    ): Boolean =
        if (candidate.kind == AnnouncementKind.EVENT) {
            InterestField.EVENT_NETWORK.json() in interests
        } else {
            candidate.interestFields.any(interests::contains)
        }

    private fun ProfileResponse.toApplicant() =
        ApplicantProfile(ageBand, region, startupStage, statuses.toSet(), schoolLevel, industry)

    private companion object {
        // A scholarship's own field and the education field the portals add to every scholarship.
        val SCHOLARSHIP_FIELDS = setOf(InterestField.SCHOLARSHIP.json(), InterestField.MENTORING_EDUCATION.json())
        val VERDICT_RANK = mapOf(Verdict.ELIGIBLE to 0, Verdict.NEEDS_CHECK to 1, Verdict.INELIGIBLE to 2)
        val SPACES = Regex("\\s+")

        // Ineligible last; before that interests first, then programs open where the member lives.
        val ORDER: Comparator<Judged> =
            compareBy<Judged> { it.result.verdict == Verdict.INELIGIBLE }
                .thenBy { !it.applicable }
                .thenBy { !it.interestMatch }
                .thenBy { it.misfit }
                .thenBy { !it.nearby }
                .thenBy { VERDICT_RANK.getValue(it.result.verdict) }
                .thenBy { it.candidate.applyEndDate ?: LocalDate.MAX }
                .thenBy { it.candidate.id }
    }
}
