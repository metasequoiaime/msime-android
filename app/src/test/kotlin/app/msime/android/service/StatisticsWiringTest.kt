package app.msime.android.service

import android.text.InputType
import app.msime.android.data.dataExecutor
import app.msime.android.data.statistics.CharCounts
import app.msime.android.data.statistics.DayStats
import app.msime.android.data.statistics.StatisticsStore
import app.msime.android.keyboard.KeyAction
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatisticsWiringTest {
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    private fun switchOn(vararg keys: String) {
        val editor = settingsPreferences().edit()
        keys.forEach { editor.putBoolean(it, true) }
        editor.commit()
    }

    private fun settle() {
        val done = CountDownLatch(1)
        dataExecutor.execute { done.countDown() }
        check(done.await(10, TimeUnit.SECONDS))
    }

    private fun recorded(): DayStats {
        settle()
        return StatisticsStore(application).read().days.single()
    }

    private fun nothingRecorded() {
        settle()
        assertFalse(application.getDatabasePath("statistics.db").exists())
    }

    private fun log(): String {
        settle()
        val directory = File(application.noBackupFilesDir, "diagnostics")
        return directory.listFiles().orEmpty().joinToString("") { it.readText() }
    }

    @Test
    fun aCommittedWordCountsItsCharactersKeysAndSelection() {
        switchOn("statistics.enabled")
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        keyboard.press(KeyAction.Space)
        val day = recorded()
        assertEquals(CharCounts(chinese = 2), day.chars)
        assertEquals(listOf(5L, 1L, 1L), listOf(day.keyPresses, day.firstChoices, day.selections))
    }

    @Test
    fun pastingFromTheClipboardPanelCountsOnlyWhatWasBeingTyped() {
        switchOn("statistics.enabled")
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        keyboard.service.onEntryTap("粘贴的内容")
        assertEquals(CharCounts(chinese = 2), recorded().chars)
        assertEquals(listOf("你好粘贴的内容"), keyboard.committed)
    }

    @Test
    fun aPasswordFieldRecordsNothing() {
        switchOn("statistics.enabled", "general.diagnostic_log")
        val keyboard = ServiceHarness(password)
        keyboard.type("abc")
        nothingRecorded()
        assertFalse(log(), "input_started" in log())
    }

    @Test
    fun switchedOffNothingIsRecorded() {
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        keyboard.press(KeyAction.Space)
        nothingRecorded()
        assertEquals("", log())
    }

    @Test
    fun theDiagnosticLogNamesLifecycleEventsWithoutWhatWasTyped() {
        switchOn("general.diagnostic_log")
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        keyboard.press(KeyAction.Space)
        keyboard.service.onDestroy()
        val text = log()
        val events = listOf(
            "service_started",
            "dictionary_loaded duration_ms=",
            "input_started scheme=0",
            "service_stopped"
        )
        for (event in events) {
            assertTrue(text, event in text)
        }
        assertFalse(text, "nihao" in text || "你好" in text)
    }

    @Test
    fun countsFromAnEarlierVersionMoveOverWhenTheKeyboardStarts() {
        settingsPreferences().edit().putInt("stats_chars", 9).commit()
        ServiceHarness()
        settle()
        assertEquals(9L, StatisticsStore(application).read().carriedOver?.chars)
        assertTrue(settingsPreferences().getBoolean("statistics.enabled", false))
    }
}
