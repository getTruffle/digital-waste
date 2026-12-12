package app.gettruffle.global.common.time

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")

fun Clock.todayInSeoul(): LocalDate = LocalDate.now(withZone(SEOUL))

fun LocalDate.seoulRange(): OpenEndRange<Instant> = startInSeoul()..<plusDays(1).startInSeoul()

fun YearMonth.seoulRange(): OpenEndRange<Instant> = atDay(1).startInSeoul()..<plusMonths(1).atDay(1).startInSeoul()

private fun LocalDate.startInSeoul(): Instant = atStartOfDay(SEOUL).toInstant()
