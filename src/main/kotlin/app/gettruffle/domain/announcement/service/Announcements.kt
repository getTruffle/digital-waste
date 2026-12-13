package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.AnnouncementDetailResponse
import app.gettruffle.domain.announcement.dto.AnnouncementFilter
import app.gettruffle.domain.announcement.dto.AnnouncementKind
import app.gettruffle.domain.announcement.dto.AnnouncementProfileResponse
import app.gettruffle.domain.announcement.dto.AnnouncementStatus
import app.gettruffle.domain.announcement.dto.AnnouncementSummaryResponse
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.SitemapEntry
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
        return PageResponse.of(found) { it.toSummaryResponse(today, profilesById[it.id]) }
    }

    @Transactional(readOnly = true)
    fun get(id: UUID): AnnouncementDetailResponse {
        val announcement =
            announcements.findByIdOrNull(id) ?: throw BusinessException(AnnouncementErrorCode.ANNOUNCEMENT_NOT_FOUND)
        return announcement.toDetailResponse(clock.todayInSeoul(), profiles.detail(id))
    }

    @Transactional(readOnly = true)
    fun sitemap(): List<SitemapEntry> = announcements.findSitemap(PageRequest.of(0, SITEMAP_LIMIT))

    private fun Announcement.toSummaryResponse(
        today: LocalDate,
        profile: AnnouncementProfileResponse?,
    ) = AnnouncementSummaryResponse(
        id = id,
        source = source,
        title = title,
        organization = organization,
        category = category,
        applyStartDate = applyStartDate,
        applyEndDate = applyEndDate,
        rolling = rolling,
        status = AnnouncementStatus.of(applyStartDate, applyEndDate, today),
        attribution = source.attribution(originalUrl),
        notices = LegalNotices.ANNOUNCEMENT,
        profile = profile,
    )

    private fun Announcement.toDetailResponse(
        today: LocalDate,
        profile: AnnouncementProfileResponse?,
    ) = AnnouncementDetailResponse(
        id = id,
        source = source,
        title = title,
        organization = organization,
        category = category,
        applyStartDate = applyStartDate,
        applyEndDate = applyEndDate,
        rolling = rolling,
        status = AnnouncementStatus.of(applyStartDate, applyEndDate, today),
        updatedAt = checkNotNull(updatedAt),
        attribution = source.attribution(originalUrl),
        notices = LegalNotices.ANNOUNCEMENT,
        profile = profile,
    )

    private companion object {
        // The sitemap protocol caps a single file at 50,000 URLs.
        const val SITEMAP_LIMIT = 50_000
    }
}
