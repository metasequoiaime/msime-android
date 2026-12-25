/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

import java.time.LocalDate

private const val MILLIS_PER_MINUTE = 60_000.0

data class PeakDay(val date: LocalDate, val chars: Int)

data class FastestDay(val date: LocalDate, val speed: Double)

data class StatisticsSummary(
    val today: CharCounts,
    val total: CharCounts,
    val recordedDays: Int,
    val dailyAverage: Double,
    val currentStreak: Int,
    val longestStreak: Int,
    val todaySpeed: Double,
    val averageSpeed: Double,
    val fastest: FastestDay?,
    val peak: PeakDay?,
    val firstChoiceRate: Double?
)

fun speed(chars: CharCounts, activeMillis: Long): Double {
    if (activeMillis <= 0) return 0.0
    return (chars.chinese + chars.latin) / maxOf(1.0, activeMillis / MILLIS_PER_MINUTE)
}

fun summarize(days: List<DayStats>, today: LocalDate): StatisticsSummary {
    val recorded = days.filter { it.recorded }.sortedBy { it.date }
    val todayRow = recorded.firstOrNull { it.date == today }
    val total = recorded.fold(CharCounts()) { sum, day -> sum + day.chars }
    val selections = days.sumOf { it.selections }
    val dates = recorded.map { it.date }
    return StatisticsSummary(
        today = todayRow?.chars ?: CharCounts(),
        total = total,
        recordedDays = recorded.size,
        dailyAverage = if (recorded.isEmpty()) 0.0 else total.total.toDouble() / recorded.size,
        currentStreak = currentStreak(dates.toSet(), today),
        longestStreak = longestStreak(dates),
        todaySpeed = todayRow?.let { speed(it.chars, it.activeMillis) } ?: 0.0,
        averageSpeed = speed(total, recorded.sumOf { it.activeMillis }),
        fastest = recorded.filter { it.activeMillis >= MILLIS_PER_MINUTE }
            .map { FastestDay(it.date, speed(it.chars, it.activeMillis)) }
            .maxByOrNull { it.speed },
        peak = recorded.filter { it.chars.total > 0 }
            .maxByOrNull { it.chars.total }
            ?.let { PeakDay(it.date, it.chars.total) },
        firstChoiceRate = if (selections == 0L) null else days.sumOf { it.firstChoices }.toDouble() / selections
    )
}

private fun currentStreak(dates: Set<LocalDate>, today: LocalDate): Int {
    val end = if (today in dates) today else today.minusDays(1)
    return generateSequence(end) { it.minusDays(1) }.takeWhile { it in dates }.count()
}

private fun longestStreak(ascending: List<LocalDate>): Int {
    var longest = 0
    var run = 0
    var previous: LocalDate? = null
    for (date in ascending) {
        run = if (previous?.plusDays(1) == date) run + 1 else 1
        longest = maxOf(longest, run)
        previous = date
    }
    return longest
}
