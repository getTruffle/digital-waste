package app.gettruffle.domain.ingestion.service

import java.time.DateTimeException
import java.time.LocalDate

object KoreanDates {
    // Open-until-filled phrasing from K-Startup and Bizinfo (2026-12). "Until closed/filled" phrases keep their
    // trailing time suffix so a bare "closed" status is never read as open.
    private val ROLLING_WORDS =
        listOf(
            "상시",
            "수시",
            "선착순",
            "소진",
            "추후 공지",
            "추후공지",
            "별도 공지",
            "별도공지",
            "완료시",
            "완료 시",
            "마감시",
            "마감 시",
            "충족시",
            "충족 시",
        )
    private val FORMATS =
        listOf(
            Regex("""^(\d{4})(\d{2})(\d{2})$"""),
            Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T].*)?$"""),
            Regex("""^(\d{4})\.\s*(\d{1,2})\.\s*(\d{1,2})\.?(?:\s.*)?$"""),
        )

    fun isRolling(raw: String?): Boolean = raw != null && ROLLING_WORDS.any { it in raw }

    // Null for anything that is not a real calendar date; callers decide whether that is an error.
    fun parse(raw: String?): LocalDate? {
        val text = raw?.trim().orEmpty()
        val match = FORMATS.firstNotNullOfOrNull { it.matchEntire(text) } ?: return null
        val (year, month, day) = match.destructured
        return try {
            LocalDate.of(year.toInt(), month.toInt(), day.toInt())
        } catch (_: DateTimeException) {
            null
        }
    }
}
