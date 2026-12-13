package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.AnnouncementProfileResponse
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.ProfileBacklog
import app.gettruffle.domain.announcement.dto.ProfileBatch
import app.gettruffle.domain.announcement.dto.ProfileCursor
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.entity.Announcement
import app.gettruffle.domain.announcement.entity.AnnouncementProfile
import app.gettruffle.domain.announcement.repository.AnnouncementProfileRepository
import app.gettruffle.domain.announcement.repository.AnnouncementRepository
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.core.type.TypeReference
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.util.UUID

// Stores the common-format copy analysis builds; the original announcement row is never touched here.
@Service
class AnnouncementProfiles(
    private val announcements: AnnouncementRepository,
    private val profiles: AnnouncementProfileRepository,
    private val json: JsonMapper,
    private val clock: Clock,
) {
    @Transactional(readOnly = true)
    fun pending(
        profileVersion: Int,
        limit: Int,
        after: ProfileCursor = ProfileCursor.START,
    ): ProfileBatch {
        val found =
            announcements.findWithoutCurrentProfile(
                profileVersion,
                after.firstSeenAt,
                after.id,
                PageRequest.of(0, limit),
            )
        return ProfileBatch(
            found.map { it.toProfileInput() },
            found.lastOrNull()?.let { ProfileCursor(it.firstSeenAt, it.id) },
        )
    }

    @Transactional(readOnly = true)
    fun backlog(
        profileVersion: Int,
        changedBefore: Instant,
        sample: Int,
    ): ProfileBacklog {
        val found =
            announcements.findStaleWithoutCurrentProfile(
                profileVersion,
                changedBefore,
                PageRequest.of(0, sample),
            )
        return ProfileBacklog(found.totalElements, found.content.firstOrNull()?.updatedAt, found.content.map { it.id })
    }

    // The content hash recorded is the one the copy was built from, so a change made meanwhile is rebuilt next run.
    @Transactional
    fun save(
        input: ProfileInput,
        profileVersion: Int,
        draft: ProfileDraft,
    ) {
        val document =
            linkedMapOf(
                "schemaVersion" to DOCUMENT_SCHEMA_VERSION,
                "places" to draft.places,
                "conditions" to draft.conditions,
                "sections" to draft.sections,
            )
        profiles.upsert(
            id = UuidVersion7Strategy.INSTANCE.generateUuid(null),
            announcementId = input.id,
            profileVersion = profileVersion,
            contentHash = input.contentHash,
            kind = draft.kind.name,
            applicantType = draft.applicantType.name,
            periodType = draft.periodType.name,
            linkKind = draft.linkKind.name,
            loan = draft.loan,
            // Vocabulary values are lowercase words, so a comma-joined list is unambiguous.
            interestFields = draft.interestFields.joinToString(","),
            regions = draft.regions.joinToString(","),
            document = json.writeValueAsString(document),
            now = clock.instant(),
        )
    }

    internal fun summaries(announcementIds: Collection<UUID>): Map<UUID, AnnouncementProfileResponse> =
        profiles.findAllByAnnouncementIdIn(announcementIds).associate { it.announcementId to it.toResponse() }

    internal fun detail(announcementId: UUID): AnnouncementProfileResponse? =
        profiles.findByAnnouncementId(announcementId)?.toResponse()

    private fun AnnouncementProfile.toResponse() =
        AnnouncementProfileResponse(
            kind = kind,
            applicantType = applicantType,
            interestFields = interestFields,
            places = json.convertValue(document["places"] ?: emptyList<Any>(), PLACES),
            periodType = periodType,
            linkKind = linkKind,
            loan = loan,
        )

    private fun Announcement.toProfileInput() =
        ProfileInput(
            id = id,
            source = source,
            title = title,
            organization = organization,
            category = category,
            applyStartDate = applyStartDate,
            applyEndDate = applyEndDate,
            rolling = rolling,
            bodyText = bodyText,
            sourceHints = sourceHints,
            contentHash = contentHash,
        )

    private companion object {
        const val DOCUMENT_SCHEMA_VERSION = 2
        val PLACES = object : TypeReference<List<Place>>() {}
    }
}
