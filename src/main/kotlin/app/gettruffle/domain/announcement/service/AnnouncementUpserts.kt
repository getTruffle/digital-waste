package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import app.gettruffle.domain.announcement.dto.Source
import app.gettruffle.domain.announcement.dto.UpsertOutcome
import app.gettruffle.domain.announcement.repository.AnnouncementRepository
import app.gettruffle.global.common.time.SEOUL
import app.gettruffle.global.common.time.todayInSeoul
import org.hibernate.id.uuid.UuidVersion7Strategy
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Service
class AnnouncementUpserts(
    private val announcements: AnnouncementRepository,
    private val json: JsonMapper,
    private val clock: Clock,
) {
    @Transactional
    fun upsert(draft: AnnouncementDraft): UpsertOutcome {
        val id = UuidVersion7Strategy.INSTANCE.generateUuid(null)
        val hash = ContentHash.of(draft)
        val previousHash =
            announcements.upsert(
                id = id,
                source = draft.source.name,
                externalId = draft.externalId,
                title = draft.title,
                organization = draft.organization,
                category = draft.category,
                applyStartDate = draft.applyStartDate,
                applyEndDate = draft.applyEndDate,
                rolling = draft.rolling,
                originalUrl = draft.originalUrl,
                bodyText = draft.bodyText,
                sourceHints = json.writeValueAsString(draft.sourceHints),
                rawPayload = draft.rawPayload,
                contentHash = hash,
                now = clock.instant(),
            )
        return when (previousHash) {
            null -> UpsertOutcome.CREATED.also { markDuplicate(id, draft) }
            hash -> UpsertOutcome.UNCHANGED
            else -> UpsertOutcome.UPDATED
        }
    }

    @Transactional(readOnly = true)
    fun openCount(source: Source): Int = announcements.countOpen(source.name, clock.todayInSeoul()).toInt()

    // Programmes seen in the baseline run that ended since its day, before today in Seoul, and are not in the new batch:
    // a date-filtered feed drops them without being broken. A feed that keeps listing closed programmes still has them,
    // and rows the baseline run never saw were never part of its count, so neither is counted.
    @Transactional(readOnly = true)
    fun endedSince(
        source: Source,
        baselineStartedAt: Instant,
        listed: Collection<String>,
    ): Int {
        val today = clock.todayInSeoul()
        val since = baselineStartedAt.atZone(SEOUL).toLocalDate()
        if (listed.isEmpty()) {
            return announcements
                .countEndedBetween(
                    source.name,
                    since,
                    today,
                    baselineStartedAt,
                ).toInt()
        }
        return announcements
            .countEndedBetweenExcept(source.name, since, today, baselineStartedAt, listed.distinct())
            .toInt()
    }

    // Only announcements already stored are closed, so closed programmes never seen open are not added.
    @Transactional
    fun markClosed(
        source: Source,
        externalIds: Collection<String>,
    ): Int {
        val today = clock.todayInSeoul()
        return externalIds.distinct().chunked(CLOSE_CHUNK).sumOf { announcements.markClosed(source.name, it, today) }
    }

    // Cross-source duplicates are only flagged; both rows stay visible until someone reviews them.
    private fun markDuplicate(
        id: UUID,
        draft: AnnouncementDraft,
    ) {
        val organization = draft.organization ?: return
        val applyEndDate = draft.applyEndDate ?: return
        val key = DuplicateKey.title(draft.title)
        val original =
            announcements
                .findDuplicateCandidates(draft.source, organization, applyEndDate)
                .firstOrNull { DuplicateKey.title(it.title) == key } ?: return
        announcements.markDuplicate(id, original.id)
    }

    private companion object {
        const val CLOSE_CHUNK = 1_000
    }
}

object DuplicateKey {
    private val IGNORED = Regex("[^\\p{L}\\p{N}]")

    fun title(title: String): String = IGNORED.replace(title.lowercase(), "")
}
