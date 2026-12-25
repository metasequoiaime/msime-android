package app.msime.android.data.statistics

import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatisticsRecorderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val settings by lazy { SettingsStore(context) }
    private val store by lazy { StatisticsStore(context) }
    private var allowed = true
    private var now = Instant.parse("2026-03-31T01:00:00Z")
    private var zone = ZoneId.of("Asia/Shanghai")
    private val queued = ArrayDeque<Runnable>()
    private var immediately = true
    private val recorder by lazy {
        StatisticsRecorder(
            store,
            settings,
            { allowed },
            Executor { if (immediately) it.run() else queued.add(it) },
            { ZonedDateTime.ofInstant(now, zone) }
        )
    }
    private val today = LocalDate.of(2026, 3, 31)

    private fun enable(on: Boolean = true) = settings.setBool(SettingKeys.StatisticsEnabled.STORAGE, on)

    private fun later(seconds: Long) {
        now = now.plusSeconds(seconds)
    }

    private fun recordEverything() {
        recorder.committed("你好")
        recorder.letterKey()
        recorder.selected(0)
    }

    @Test
    fun aFreshInstallRecordsNothingAndCreatesNoDatabase() {
        recordEverything()
        assertFalse(context.getDatabasePath("statistics.db").exists())
    }

    @Test
    fun sensitiveFieldsRecordNothing() {
        enable()
        allowed = false
        recordEverything()
        assertFalse(context.getDatabasePath("statistics.db").exists())
    }

    @Test
    fun countsTimeKeysAndSelectionsLandInTheLocalDayAndHour() {
        enable()
        recorder.committed("你好")
        later(4)
        recorder.committed("a。")
        recorder.letterKey()
        recorder.letterKey()
        recorder.selected(0)
        recorder.selected(3)
        val snapshot = store.read()
        assertEquals(listOf(DayStats(today, CharCounts(2, 1, 0, 1, 0), 4_000, 2, 1, 2)), snapshot.days)
        assertEquals(listOf(HourStats(today, 9, 4, 4_000)), snapshot.hours)
    }

    @Test
    fun anUpgradeWithCountsKeepsRecordingAndCarriesTheCountsOver() {
        settings.raw().edit().putInt("stats_chars", 12).putInt("stats_keys", 30).putLong("stats_ms", 9_000).commit()
        carryOverLegacyCounts(settings, store)
        assertTrue(settings.getBool(SettingKeys.StatisticsEnabled.STORAGE, false))
        assertEquals(Snapshot(carriedOver = CarriedOver(12, 30)), store.read())
        assertFalse(settings.raw().contains("stats_chars"))
        assertFalse(settings.raw().contains("stats_keys"))
        assertFalse(settings.raw().contains("stats_ms"))
        carryOverLegacyCounts(settings, store)
        assertEquals(CarriedOver(12, 30), store.read().carriedOver)
    }

    @Test
    fun countsThatCannotBeCarriedOverStayWhereTheyAre() {
        context.getDatabasePath("statistics.db").mkdirs()
        settings.raw().edit().putInt("stats_chars", 3).commit()
        carryOverLegacyCounts(settings, store)
        assertEquals(3, settings.statChars())
    }
}
