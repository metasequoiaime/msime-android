/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import app.msime.android.data.statistics.DayStats
import app.msime.android.data.statistics.HourStats
import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val RECENT_DAYS = 30L
private const val HEAT_LEVELS = 4

data class HeatCell(val date: LocalDate, val chars: Int, val level: Int)

fun heatLevel(chars: Int, max: Int): Int =
    if (chars <= 0) 0 else ((chars.toLong() * HEAT_LEVELS + max - 1) / max).toInt()

fun heatCalendar(days: List<DayStats>, today: LocalDate): List<HeatCell> {
    val start = today.minusYears(1).plusDays(1)
    val chars = days.filter { it.date in start..today }.associate { it.date to it.chars.total }
    val max = chars.values.maxOrNull() ?: 0
    return generateSequence(start) { it.plusDays(1) }
        .takeWhile { it <= today }
        .map { HeatCell(it, chars[it] ?: 0, heatLevel(chars[it] ?: 0, max)) }
        .toList()
}

fun hoursOf(hours: List<HourStats>, day: LocalDate): List<Long> {
    val chars = hours.filter { it.date == day }.associate { it.hour to it.chars }
    return List(24) { chars[it] ?: 0L }
}

fun recentDays(days: List<DayStats>, today: LocalDate): List<DayStats> {
    val first = today.minusDays(RECENT_DAYS - 1)
    return days.filter { it.recorded && it.date in first..today }.sortedByDescending { it.date }
}

fun formatDuration(millis: Long): String = when {
    millis < MINUTE -> "不足 1 分钟"
    millis < 10 * MINUTE -> String.format(Locale.ROOT, "%.1f 分钟", millis.toDouble() / MINUTE)
    millis < HOUR -> "${millis / MINUTE} 分钟"
    else -> "${millis / HOUR} 小时 ${millis % HOUR / MINUTE} 分"
}

fun formatSpeed(speed: Double): String = "${speed.roundToInt()} 字/分"

fun formatRate(rate: Double?): String = if (rate == null) "–" else "${(rate * 100).roundToInt()}%"
