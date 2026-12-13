package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.ProfileInput
import app.gettruffle.domain.announcement.entity.Announcement
import app.gettruffle.domain.announcement.repository.AnnouncementRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

// The original public fields other domains derive their own data from (common-format copy, LLM analysis).
@Service
class AnnouncementOriginals(
    private val announcements: AnnouncementRepository,
) {
    @Transactional(readOnly = true)
    fun find(ids: Collection<UUID>): List<ProfileInput> = announcements.findAllById(ids).map { it.toProfileInput() }
}

internal fun Announcement.toProfileInput() =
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
