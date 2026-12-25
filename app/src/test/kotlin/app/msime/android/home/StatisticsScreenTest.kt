package app.msime.android.home

import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.R
import app.msime.android.data.dataExecutor
import app.msime.android.data.statistics.CharCounts
import app.msime.android.data.statistics.Increment
import app.msime.android.data.statistics.Retention
import app.msime.android.data.statistics.Snapshot
import app.msime.android.data.statistics.StatisticsStore
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.time.LocalDate
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StatisticsScreenTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val store by lazy { StatisticsStore(context) }
    private val settings by lazy { SettingsStore(context) }

    private fun settle() {
        repeat(2) {
            val done = CountDownLatch(1)
            dataExecutor.execute { done.countDown() }
            check(done.await(10, TimeUnit.SECONDS))
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun open() = Robolectric.buildActivity(StatisticsActivity::class.java).setup().get().also { settle() }

    private fun views(view: View): Sequence<View> = sequence {
        if (view.visibility != View.VISIBLE) return@sequence
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(views(view.getChildAt(i)))
    }

    private fun StatisticsActivity.views() = views(findViewById(android.R.id.content))

    private fun StatisticsActivity.text() =
        views().filterIsInstance<TextView>().joinToString("\n") { it.text.toString() }

    private fun StatisticsActivity.click(label: String) {
        views().filterIsInstance<TextView>().first { it.text.toString() == label }.performClick()
        settle()
    }

    private fun write() {
        val today = LocalDate.now()
        store.add(Increment(today, 9, CharCounts(chinese = 81), activeMillis = 1_900), Retention.FOREVER)
    }

    @Test
    fun everyRetentionChoiceHasAName() {
        val names = context.resources.getStringArray(R.array.statistics_retention_names)

        assertEquals(Retention.entries.size, names.size)
    }

    @Test
    fun offAndEmptyShowsOnlyTheSwitchAndTheExplanation() {
        val text = open().text()
        assertTrue(text, "只在本机记录字数、活跃时长、按键次数和选词次数，不记录输入内容，不联网。" in text)
        assertTrue(text, "累计" !in text)
        assertTrue(text, "清空统计数据" !in text)
    }

    @Test
    fun recordedDataStaysVisibleWhileOff() {
        write()
        val text = open().text()
        assertTrue(text, "统计当前已关闭" in text)
        assertTrue(text, "81 字/分" in text)
        assertTrue(text, "首选命中率" in text)
        assertTrue(text, "–" in text)
    }

    @Test
    fun countsFromBeforeTheUpgradeAreShownApart() {
        settings.raw().edit().putInt("stats_chars", 42).putInt("stats_keys", 77).commit()
        val text = open().text()
        assertTrue(text, "升级前累计：字数 42 · 按键 77" in text)
    }

    private fun StatisticsActivity.switch() = views().filterIsInstance<CompoundButton>().first()

    private fun countBeforeTheUpgrade() {
        settings.raw().edit().putInt("stats_chars", 42).putInt("stats_keys", 77).commit()
    }

    @Test
    fun someoneWhoWasCountedWithoutASwitchSeesItOnAndCanTurnItOffForGood() {
        countBeforeTheUpgrade()
        val screen = open()
        assertTrue(screen.switch().isChecked)

        screen.switch().toggle()
        settle()

        assertFalse(open().switch().isChecked)
        assertEquals(42L, store.read().carriedOver?.chars)
    }

    @Test
    fun someoneWhoHadTurnedStatisticsOffStaysOffAndKeepsTheOldCounts() {
        settings.setBool(SettingKeys.StatisticsEnabled.STORAGE, false)
        countBeforeTheUpgrade()

        val screen = open()

        assertFalse(screen.switch().isChecked)
        assertTrue(screen.text(), "升级前累计：字数 42 · 按键 77" in screen.text())
    }

    @Test
    fun clearingRemovesTheCountsFromBeforeTheUpgradeForGood() {
        countBeforeTheUpgrade()
        val screen = open()

        screen.click("清空统计数据")
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()

        assertEquals(Snapshot(), store.read())
        assertEquals(0, settings.statChars() + settings.statKeys())
        assertTrue("升级前累计" !in open().text())
    }

    @Test
    fun clearingAsksOnceAndLeavesTheSwitchAlone() {
        settings.setBool(SettingKeys.StatisticsEnabled.STORAGE, true)
        write()
        val screen = open()
        screen.click("清空统计数据")
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEGATIVE).performClick()
        settle()
        assertEquals(1, store.read().days.size)
        screen.click("清空统计数据")
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        settle()
        assertEquals(Snapshot(), store.read())
        assertTrue(settings.getBool(SettingKeys.StatisticsEnabled.STORAGE, false))
        assertTrue(screen.text(), "还没有统计数据" in screen.text())
    }
}
