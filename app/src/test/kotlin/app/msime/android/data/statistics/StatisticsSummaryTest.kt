package app.msime.android.data.statistics

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class StatisticsSummaryTest {
    private val today = LocalDate.of(2026, 5, 6)

    private fun day(
        dayOfMonth: Int,
        chinese: Int = 1,
        latin: Int = 0,
        digit: Int = 0,
        active: Long = 0,
        firstChoices: Long = 0,
        selections: Long = 0
    ) = DayStats(
        LocalDate.of(2026, 5, dayOfMonth),
        CharCounts(chinese = chinese, latin = latin, digit = digit),
        active,
        0,
        firstChoices,
        selections
    )

    private fun summary(vararg days: DayStats) = summarize(days.toList(), today)

    @Test
    fun averageSpeedIsAllLettersOverAllActiveTime() {
        val result = summary(day(5, chinese = 100, active = 60_000), day(6, chinese = 20, active = 180_000))
        assertEquals(30.0, result.averageSpeed, 0.001)
    }

    @Test
    fun totalsAndTheDailyAverageSkipDaysWithNothingTyped() {
        val result = summary(
            day(1, chinese = 10),
            day(3, chinese = 5),
            day(4, chinese = 0, selections = 7),
            day(6, chinese = 3)
        )
        assertEquals(3, result.today.total)
        assertEquals(18L, result.total.total.toLong())
        assertEquals(3, result.recordedDays)
        assertEquals(6.0, result.dailyAverage, 0.001)
    }

    @Test
    fun streaksFromTheExamples() {
        val broken = summary(day(1), day(2), day(3), day(5))
        assertEquals(1, broken.currentStreak)
        assertEquals(3, broken.longestStreak)
        assertEquals(2, summary(day(4), day(5)).currentStreak)
        assertEquals(3, summary(day(4), day(5), day(6)).currentStreak)
        assertEquals(0, summary(day(3), day(4)).currentStreak)
        assertEquals(0, summary().longestStreak)
    }
}
