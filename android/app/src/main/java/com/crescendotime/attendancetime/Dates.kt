package com.crescendotime.attendancetime

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

private val L = Locale.ENGLISH
fun hm(min: Int) = "${min / 60}:${"%02d".format(min % 60)}"
/** The server's offset from UTC in seconds. Days and times follow it, whatever this phone's time zone says. */
@Volatile var serverOffset: Int? = null
private fun zone(): ZoneId = serverOffset?.let { ZoneOffset.ofTotalSeconds(it) } ?: ZoneId.systemDefault()

fun clock(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone()).let { hm(it.hour * 60 + it.minute) }
fun LocalDate.long() = "${dayOfWeek.getDisplayName(TextStyle.SHORT, L)}, $dayOfMonth ${month.getDisplayName(TextStyle.SHORT, L)} $year"
fun LocalDate.short() = "$dayOfMonth ${month.getDisplayName(TextStyle.SHORT, L)} $year"
fun YearMonth.title() = "${month.getDisplayName(TextStyle.FULL, L)} $year"
fun dayAndMinute(ms: Long): Pair<LocalDate, Int> = Instant.ofEpochMilli(ms).atZone(zone()).let { it.toLocalDate() to it.hour * 60 + it.minute }
fun left(min: Int) = if (min >= 60) "${min / 60} h ${min % 60} min left" else "$min min left"
