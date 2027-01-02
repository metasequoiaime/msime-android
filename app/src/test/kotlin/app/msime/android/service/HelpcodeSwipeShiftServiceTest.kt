package app.msime.android.service

import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.settings.ChineseScheme
import app.msime.android.settings.SettingKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class HelpcodeSwipeShiftServiceTest {
    private fun fullPinyin(direction: Int): ServiceHarness {
        settingsPreferences().edit()
            .putBoolean("helpcode.quanpin_helpcode", true)
            .putInt("swipe_symbol_direction", direction)
            .commit()
        return ServiceHarness()
    }

    private fun KeyboardView.laidOut(): KeyboardView {
        measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        layout(0, 0, measuredWidth, measuredHeight)
        return this
    }

    private fun KeyboardView.shiftCell(): RectF {
        fun field(name: String): Any? = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(this)
        val rows = field("rows") as List<*>
        val rects = field("keyRects") as List<*>
        rows.forEachIndexed { r, row ->
            (row as List<*>).forEachIndexed { c, key ->
                if ((key as KeyboardLayouts.Key).action == KeyAction.Shift) return (rects[r] as List<*>)[c] as RectF
            }
        }
        error("no shift key")
    }

    private fun ServiceHarness.swipeShift(dy: Float) {
        val cell = keyboardView.laidOut().shiftCell()
        listOf(
            MotionEvent.ACTION_DOWN to 0f,
            MotionEvent.ACTION_MOVE to dy,
            MotionEvent.ACTION_UP to dy
        ).forEach { (action, offset) ->
            val event = MotionEvent.obtain(0, 0, action, cell.centerX(), cell.centerY() + offset, 0)
            keyboardView.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun ServiceHarness.tapShift() {
        val cell = keyboardView.laidOut().shiftCell()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(0, 0, action, cell.centerX(), cell.centerY(), 0)
            keyboardView.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun ServiceHarness.shiftName(): String {
        val provider = keyboardView.accessibilityNodeProvider
        val names = (0 until 1000).mapNotNull {
            provider.createAccessibilityNodeInfo(it)?.contentDescription?.toString()
        }
        val offered = listOf("上档", "上档，下一个字母大写", "上档，大写锁定", "分词")
        return names.single { it in offered }
    }

    @Test
    fun theQuoteOnShiftIsTypedAsPrintedWhateverTheMarksAre() {
        for (chineseMarks in listOf(true, false)) {
            settingsPreferences().edit().putBoolean("opt_chinese_punctuation", chineseMarks).commit()
            val keyboard = fullPinyin(1)
            keyboard.swipeShift(40f)
            assertEquals(listOf("'"), keyboard.committed)
        }
    }

    @Test
    fun aSwipeAgainstTheSymbolDirectionUppercasesTheNextLetterForFullPinyinHelpcode() {
        val keyboard = fullPinyin(1)
        keyboard.type("a")
        keyboard.swipeShift(-40f)
        assertEquals("上档，下一个字母大写", keyboard.shiftName())
        keyboard.press(KeyAction.Letter('e'))
        assertEquals("分词", keyboard.shiftName())
        keyboard.swipeShift(-40f)
        keyboard.press(KeyAction.Letter('k'))

        assertEquals("a EK", keyboard.engine.preedit())
        val shown = keyboard.engine.candidates().map { it.text }
        assertTrue("阿" in shown)
        assertFalse("啊" in shown)
    }

    @Test
    fun aDownSwipeUppercasesTheNextLetterWhenSymbolsAreTypedUpwards() {
        val keyboard = fullPinyin(2)
        keyboard.type("a")
        keyboard.swipeShift(40f)
        keyboard.press(KeyAction.Letter('e'))
        keyboard.swipeShift(40f)
        keyboard.press(KeyAction.Letter('k'))

        assertEquals("a EK", keyboard.engine.preedit())
        val shown = keyboard.engine.candidates().map { it.text }
        assertTrue("阿" in shown)
        assertFalse("啊" in shown)
    }

    @Test
    fun twoSwipesLockCapitalsAndATapOnTheLockBringsTheSeparatorBack() {
        val keyboard = fullPinyin(1)
        keyboard.type("xi")
        keyboard.swipeShift(-40f)
        keyboard.swipeShift(-40f)
        assertEquals("上档，大写锁定", keyboard.shiftName())

        keyboard.tapShift()
        assertEquals("分词", keyboard.shiftName())
        assertEquals("xi", keyboard.engine.raw())

        keyboard.tapShift()
        keyboard.type("an")
        assertEquals("xi'an", keyboard.engine.raw())
    }

    @Test
    fun offDirectionLeavesTheSeparatorKeyWithoutShift() {
        val keyboard = fullPinyin(0)
        keyboard.type("a")
        keyboard.swipeShift(40f)
        keyboard.press(KeyAction.Letter('e'))

        assertEquals("a'e", keyboard.engine.raw())
    }

    @Test
    fun aDownSwipeOnShiftCutsShuangpinWhereTheUserWantsIt() {
        settingsPreferences().edit()
            .putBoolean("helpcode.shuangpin_direct_helpcode", true)
            .putInt("swipe_symbol_direction", 1)
            .putInt(SettingKeys.InputSchema.STORAGE, ChineseScheme.SHUANGPIN.stored)
            .commit()
        val keyboard = ServiceHarness()
        keyboard.type("jm")
        keyboard.swipeShift(40f)
        keyboard.type("bkd")

        assertEquals("jm'bkd", keyboard.engine.raw())
        assertEquals("上档", keyboard.shiftName())
    }
}
