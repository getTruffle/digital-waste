package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.config.AnnouncementProperties
import app.gettruffle.domain.announcement.dto.AiSummaryResponse
import app.gettruffle.domain.announcement.dto.AiSummaryStatus
import app.gettruffle.domain.announcement.dto.AnnouncementDetailResponse
import app.gettruffle.domain.announcement.dto.AnnouncementFilter
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.AnnouncementProfileResponse
import app.gettruffle.domain.announcement.dto.AnnouncementStatus
import app.gettruffle.domain.announcement.dto.AnnouncementSummaryResponse
import app.gettruffle.domain.announcement.dto.ApplicantType
import app.gettruffle.domain.announcement.dto.Audience
import app.gettruffle.domain.announcement.dto.MatchingCandidate
import app.gettruffle.domain.announcement.dto.MatchingRow
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.ProvidedSummary
import app.gettruffle.domain.announcement.dto.SitemapEntry
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.entity.Announcement
import app.gettruffle.domain.announcement.exception.AnnouncementErrorCode
import app.gettruffle.domain.announcement.repository.AnnouncementRepository
import app.gettruffle.global.common.response.PageResponse
import app.gettruffle.global.common.time.todayInSeoul
import app.gettruffle.global.error.BusinessException
import app.gettruffle.global.error.CommonErrorCode
import app.gettruffle.global.legal.LegalNotices
import org.springframework.data.domain.PageRequest
import org.springframework.data.repository.findByIdOrNull
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.time.LocalDate
import java.util.UUID

@Service
class Announcements(
    private val announcements: AnnouncementRepository,
    private val profiles: AnnouncementProfiles,
    private val vocabulary: ProfileVocabulary,
    private val summaries: AnnouncementSummaryProvider,
    private val properties: AnnouncementProperties,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun list(
        status: AnnouncementStatus?,
        filter: AnnouncementFilter,
        page: Int,
        size: Int,
    ): PageResponse<AnnouncementSummaryResponse> {
        val known =
            vocabulary.interestFields.containsAll(filter.interestFields) &&
                (filter.region == null || filter.region in vocabulary.regions)
        if (!known) throw BusinessException(CommonErrorCode.INVALID_INPUT)
        val today = clock.todayInSeoul()
        val pageable = PageRequest.of(page, size)
        val filterKinds = filter.kinds.isNotEmpty()
        val kinds = filter.kinds.ifEmpty { AnnouncementKind.entries.toSet() }
        val filterFields = filter.interestFields.isNotEmpty()
        val fields = filter.interestFields.toTypedArray()
        val filterRegions = filter.region != null
        val regions = listOfNotNull(filter.region, Place.NATIONWIDE).toTypedArray()
        val found =
            when (status) {
                null -> {
                    announcements.findLatest(filterKinds, kinds, filterFields, fields, filterRegions, regions, pageable)
                }

                AnnouncementStatus.UPCOMING -> {
                    announcements.findUpcoming(
                        today,
                        filterKinds,
                        kinds,
                        filterFields,
                        fields,
                        filterRegions,
                        regions,
                        pageable,
                    )
                }

                AnnouncementStatus.OPEN -> {
                    announcements.findOpen(
                        today,
                        filterKinds,
                        kinds,
                        filterFields,
                        fields,
                        filterRegions,
                        regions,
                        pageable,
                    )
                }

                AnnouncementStatus.CLOSED -> {
                    announcements.findClosed(
                        today,
                        filterKinds,
                        kinds,
                        filterFields,
                        fields,
                        filterRegions,
                        regions,
                        pageable,
                    )
                }
            }
        val profilesById = profiles.summaries(found.content.map { it.id })
        val summariesById = provided(found.content)
        return PageResponse.of(found) {
            val summary = summariesById[it.id]
            it.toSummaryResponse(today, profilesById[it.id]?.withLoan(summary), aiSummary(it, summary))
        }
    }

    @Transactional(readOnly = true)
    fun get(id: UUID): AnnouncementDetailResponse {
        val announcement =
            announcements.findByIdOrNull(id) ?: throw BusinessException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND)
        val summary = provided(listOf(announcement))[id]
        return announcement.toDetailResponse(
            clock.todayInSeoul(),
            profiles.detail(id)?.withLoan(summary),
            aiSummary(announcement, summary),
        )
    }

    // Open on today's date in Seoul, the same rule as the public "open" list.
    @Transactional(readOnly = true)
    fun openForMatching(): List<MatchingCandidate> =
        announcements.findOpenForMatching(clock.todayInSeoul()).map {
            it.toCandidate()
        }

    @Transactional(readOnly = true)
    fun forMatching(id: UUID): MatchingCandidate =
        announcements.findForMatching(id)?.toCandidate()
            ?: throw BusinessException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND)

    @Transactional(readOnly = true)
    fun requireExists(id: UUID) {
        if (!announcements.existsById(id)) throw BusinessException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND)
    }

    // List items for the given ids, in no particular order; ids that do not exist are left out.
    @Transactional(readOnly = true)
    fun summaries(ids: Collection<UUID>): Map<UUID, AnnouncementSummaryResponse> {
        if (ids.isEmpty()) return emptyMap()
        val found = announcements.findAllById(ids)
        val today = clock.todayInSeoul()
        val profilesById = profiles.summaries(found.map { it.id })
        val summariesById = provided(found)
        return found.associate {
            val summary = summariesById[it.id]
            it.id to it.toSummaryResponse(today, profilesById[it.id]?.withLoan(summary), aiSummary(it, summary))
        }
    }

    @Transactional(readOnly = true)
    fun sitemap(): List<SitemapEntry> = announcements.findSitemap(PageRequest.of(0, SITEMAP_LIMIT))

    // Summaries of switched-off sources are never fetched, so they cannot leak through another field.
    private fun provided(found: List<Announcement>): Map<UUID, ProvidedSummary> =
        summaries.summaries(found.filterNot { it.source in properties.summaryHiddenSources }.map { it.id })

    private fun MatchingRow.toCandidate(): MatchingCandidate {
        val source = Source.valueOf(getSource())
        return MatchingCandidate(
            id = getId(),
            source = source,
            title = getTitle(),
            applyEndDate = getApplyEndDate(),
            contentHash = getContentHash(),
            kind = getKind()?.let(AnnouncementKind::valueOf),
            applicantType = getApplicantType()?.let(ApplicantType::valueOf),
            interestFields = getInterestFields()?.split(',')?.filter { it.isNotEmpty() }.orEmpty(),
            regions = getRegions()?.split(',')?.filter { it.isNotEmpty() }.orEmpty(),
            audience =
                getAudience()
                    ?.split(',')
                    ?.mapNotNull { Audience.parse(it) }
                    .orEmpty()
                    .toSet(),
            sourceConditions = getConditions(),
            applicable = getApplicable() ?: true,
            externalId = getExternalId(),
            summaryHidden = source in properties.summaryHiddenSources,
        )
    }

    private fun aiSummary(
        announcement: Announcement,
        summary: ProvidedSummary?,
    ): AiSummaryResponse =
        when {
            announcement.source in properties.summaryHiddenSources -> {
                EMPTY_SUMMARY.copy(status = AiSummaryStatus.HIDDEN)
            }

            summary == null -> {
                EMPTY_SUMMARY
            }

            else -> {
                AiSummaryResponse(
                    status = AiSummaryStatus.READY,
                    target = summary.target,
                    benefit = summary.benefit,
                    documents = summary.documents,
                    notice = LegalNotices.AI_SUMMARY,
                )
            }
        }

    // A loan is shown when either the title rule or a verified analysis says so; the analysis never clears it.
    private fun AnnouncementProfileResponse.withLoan(summary: ProvidedSummary?) =
        copy(
            loan =
                loan || summary?.newLoan == true,
        )

    private fun Announcement.toSummaryResponse(
        today: LocalDate,
        profile: AnnouncementProfileResponse?,
        aiSummary: AiSummaryResponse,
    ) = AnnouncementSummaryResponse(
        id = id,
        source = source,
        title = title,
        organization = organization,
        category = category,
        applyStartDate = applyStartDate,
        applyEndDate = applyEndDate,
        rolling = rolling,
        status = AnnouncementStatus.of(applyStartDate, applyEndDate, today, closedOn),
        attribution = source.attribution(originalUrl),
        notices = LegalNotices.ANNOUNCEMENT,
        profile = profile,
        aiSummary = aiSummary,
    )

    private fun Announcement.toDetailResponse(
        today: LocalDate,
        profile: AnnouncementProfileResponse?,
        aiSummary: AiSummaryResponse,
    ) = AnnouncementDetailResponse(
        id = id,
        source = source,
        title = title,
        organization = organization,
        category = category,
        applyStartDate = applyStartDate,
        applyEndDate = applyEndDate,
        rolling = rolling,
        status = AnnouncementStatus.of(applyStartDate, applyEndDate, today, closedOn),
        updatedAt = checkNotNull(updatedAt),
        attribution = source.attribution(originalUrl),
        notices = LegalNotices.ANNOUNCEMENT,
        profile = profile,
        aiSummary = aiSummary,
    )

    private companion object {
        // The sitemap protocol caps a single file at 50,000 URLs.
        const val SITEMAP_LIMIT = 50_000
        val EMPTY_SUMMARY = AiSummaryResponse(AiSummaryStatus.NOT_ANALYZED, null, null, emptyList(), null)
    }
}
