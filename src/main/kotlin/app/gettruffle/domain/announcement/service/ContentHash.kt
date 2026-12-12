package app.gettruffle.domain.announcement.service

import app.gettruffle.domain.announcement.dto.AnnouncementDraft
import tools.jackson.databind.json.JsonMapper
import java.security.MessageDigest

// Covers only the fields analysis reads, so feed-side noise (view counts, contact lines) never triggers re-analysis.
object ContentHash {
    private val mapper = JsonMapper.builder().build()

    fun of(draft: AnnouncementDraft): String {
        val fields =
            listOf(
                draft.title,
                draft.organization,
                draft.applyStartDate?.toString(),
                draft.applyEndDate?.toString(),
                draft.rolling,
                draft.bodyText,
                canonical(draft.sourceHints),
            )
        val digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(fields))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun canonical(value: Any?): Any? =
        when (value) {
            is Map<*, *> -> value.entries.associate { it.key.toString() to canonical(it.value) }.toSortedMap()
            is List<*> -> value.map(::canonical)
            else -> value
        }
}
