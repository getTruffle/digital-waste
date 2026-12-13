package app.gettruffle.domain.ingestion.client

import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper

// Owner decision (2026-12-13): keep announcements aimed at young people, students or founders. The common attributes
// list many groups at once, so a youth attribute only counts when older life stages are not listed beside it.
object SubsidyScope {
    private val WORDS = listOf("청년", "창업", "스타트업", "대학생")
    private val YOUTH_ATTRIBUTES = setOf("청년(19~29세)", "대학생", "대학원생", "창업자", "예비창업자")
    private val OLDER_ATTRIBUTES = setOf("장년(50~64세)", "노년(65세 이상)")

    fun includes(
        item: JsonNode,
        json: JsonMapper,
    ): Boolean {
        val text = listOf("PBLANC_NM", "SPORT_TRGET_CN").joinToString(" ") { item.path(it).asString("") }
        if (WORDS.any { it in text }) return true
        val attributes = attributes(item, json)
        return attributes.any { it in YOUTH_ATTRIBUTES } && attributes.none { it in OLDER_ATTRIBUTES }
    }

    // The attribute column is a JSON array written as text; anything else counts as no attributes.
    fun attributes(
        item: JsonNode,
        json: JsonMapper,
    ): List<String> {
        val raw = item.path("CMMN_ATRB_NM").asString("")
        if (raw.isBlank()) return emptyList()
        val node = runCatching { json.readTree(raw) }.getOrNull() ?: return emptyList()
        if (!node.isArray) return emptyList()
        return node.toList().map { it.asString("").trim() }.filter { it.isNotEmpty() }
    }
}
