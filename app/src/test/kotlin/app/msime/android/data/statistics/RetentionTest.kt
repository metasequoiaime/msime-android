package app.msime.android.data.statistics

import app.msime.android.settings.SettingKeys
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RetentionTest {
    private val today = LocalDate.of(2026, 3, 31)

    @Test
    fun keepsTodayAndTheDaysBeforeIt() {
        assertEquals(LocalDate.of(2026, 3, 2), Retention.of("30d").firstKept(today))
        assertEquals(LocalDate.of(2026, 1, 1), Retention.of("90d").firstKept(today))
        assertEquals(today.minusDays(179), Retention.of("180d").firstKept(today))
        assertEquals(today.minusDays(364), Retention.of("365d").firstKept(today))
    }

    @Test
    fun foreverAndUnknownValuesNeverDelete() {
        assertNull(Retention.of("forever").firstKept(today))
        assertNull(Retention.of("7d").firstKept(today))
        assertNull(Retention.of(null).firstKept(today))
    }

    @Test
    fun everyPublishedChoiceHasItsOwnPolicy() {
        assertEquals(
            SettingKeys.StatisticsRetention.VALUES,
            Retention.entries.map { it.stored }
        )
    }
}
