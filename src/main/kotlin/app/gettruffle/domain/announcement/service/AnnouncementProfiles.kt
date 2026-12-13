package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.AnnouncementProfileDetailResponse
import app.gettruffle.domain.announcement.dto.AnnouncementProfileResponse
import app.gettruffle.domain.announcement.dto.Place
import app.gettruffle.domain.announcement.dto.ProfileDraft
import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.dto.Section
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
    ): List<ProfileInput> =
        announcements.findWithoutCurrentProfile(profileVersion, PageRequest.of(0, limit)).map { it.toProfileInput() }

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
                "interestFields" to draft.interestFields,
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
            document = json.writeValueAsString(document),
            now = clock.instant(),
        )
    }

    internal fun summaries(announcementIds: Collection<UUID>): Map<UUID, AnnouncementProfileResponse> =
        profiles.findAllByAnnouncementIdIn(announcementIds).associate { it.announcementId to it.toResponse() }

    internal fun detail(announcementId: UUID): AnnouncementProfileDetailResponse? =
        profiles.findByAnnouncementId(announcementId)?.let { profile ->
            val summary = profile.toResponse()
            AnnouncementProfileDetailResponse(
                kind = summary.kind,
                applicantType = summary.applicantType,
                interestFields = summary.interestFields,
                places = summary.places,
                periodType = summary.periodType,
                linkKind = summary.linkKind,
                loan = summary.loan,
                sections = json.convertValue(profile.document["sections"] ?: emptyList<Any>(), SECTIONS),
            )
        }

    private fun AnnouncementProfile.toResponse() =
        AnnouncementProfileResponse(
            kind = kind,
            applicantType = applicantType,
            interestFields = json.convertValue(document["interestFields"] ?: emptyList<Any>(), STRINGS),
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
        const val DOCUMENT_SCHEMA_VERSION = 1
        val STRINGS = object : TypeReference<List<String>>() {}
        val PLACES = object : TypeReference<List<Place>>() {}
        val SECTIONS = object : TypeReference<List<Section>>() {}
    }
}
