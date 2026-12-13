package app.gettruffle.domain.ingestion.client

import tools.jackson.databind.JsonNode

// The portal lists every public benefit for every age. Owner decision (2026-12-13): keep the ones aimed at young
// people, students or founders, which was 1,050 of 10,873 services at the time.
object Gov24Scope {
    private const val YOUTH_WORD = "청년"
    private const val STARTUP_WORD = "창업"
    private const val STUDENT = "JA0320"
    private const val FOUNDER = "JA1101"
    private const val MIN_AGE_FROM = "JA0110"
    private const val MIN_AGE_TO = "JA0111"
    private const val YOUTH_FLOOR = 14
    private val YOUTH_CEILING = 19..39
    private const val PREGNANCY_FIELD = "임신·출산"

    // Students listed next to workers, job seekers or "none of these" mark a general benefit, not a student one.
    private val GENERAL_STATUSES = listOf("JA0326", "JA0327", "JA0322")

    fun includes(
        service: JsonNode,
        conditions: JsonNode?,
    ): Boolean {
        val name = text(service, "서비스명")
        if (YOUTH_WORD in name || YOUTH_WORD in text(service, "지원대상") || STARTUP_WORD in name) return true
        if (conditions == null) return false
        if (flag(conditions, FOUNDER)) return true
        if (flag(conditions, STUDENT) && GENERAL_STATUSES.none { flag(conditions, it) }) return true
        // Pregnancy benefits share the 18~44 band, so an age band alone does not make them youth benefits.
        return youthAgeBand(conditions) && text(service, "서비스분야") != PREGNANCY_FIELD
    }

    private fun youthAgeBand(conditions: JsonNode): Boolean {
        val from = conditions.path(MIN_AGE_FROM)
        val to = conditions.path(MIN_AGE_TO)
        return from.isNumber && to.isNumber && from.asInt() >= YOUTH_FLOOR && to.asInt() in YOUTH_CEILING
    }

    private fun flag(
        conditions: JsonNode,
        code: String,
    ) = conditions.path(code).asString("") == "Y"

    private fun text(
        node: JsonNode,
        field: String,
    ) = node.path(field).asString("")
}
