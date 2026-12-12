package app.gettruffle.domain.ingestion.service

import java.time.DateTimeException
import java.time.LocalDate

object KoreanDates {
    // Open-until-filled or undated phrasing seen in K-Startup and Bizinfo periods (2026-12 fixtures).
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
            "모집 완료",
            "모집완료",
            "모집 마감",
            "모집마감",
            "충족",
            "매월",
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
