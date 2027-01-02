package app.msime.android.service

import android.text.InputType
import android.view.MotionEvent
import android.view.View
import app.msime.android.engine.enterMode
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyAlternatives
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TouchSymbolTest {
    private fun shuangpin(layout: Int, vararg switches: Pair<String, Boolean>): ServiceHarness {
        val editor = settingsPreferences().edit().putInt("chinese_scheme", 1).putInt("shuangpin_scheme", layout)
        switches.forEach { (key, on) -> editor.putBoolean(key, on) }
        editor.commit()
        return ServiceHarness()
    }

    private val ServiceHarness.keyboard: KeyboardView get() = keyboardView

    private fun ServiceHarness.field(name: String): List<*> =
        KeyboardView::class.java.getDeclaredField(name).also { it.isAccessible = true }.get(keyboard) as List<*>

    private fun ServiceHarness.shownKeys(): List<KeyboardLayouts.Key> =
        field("rows").flatMap { row -> (row as List<*>).map { it as KeyboardLayouts.Key } }

    private fun ServiceHarness.tap(label: String) =
        keys.onKey(shownKeys().single { it.label == label }, KeyboardLayouts.ACTION_TAP)

    private fun ServiceHarness.longPressPick(key: String, choice: String) {
        val offered = checkNotNull(KeyAlternatives.of(shownKeys().single { it.label == key }.action))
        press(offered.action(offered.labels.single { it == choice }))
    }

    private fun ServiceHarness.swipeDown(label: String) {
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        val rows = field("rows")
        val row = rows.indexOfFirst { line -> (line as List<*>).any { (it as KeyboardLayouts.Key).label == label } }
        val column = (rows[row] as List<*>).indexOfFirst { (it as KeyboardLayouts.Key).label == label }
        val cell = (field("keyRects")[row] as List<*>)[column] as android.graphics.RectF
        listOf(MotionEvent.ACTION_DOWN to 0f, MotionEvent.ACTION_MOVE to 40f, MotionEvent.ACTION_UP to 40f)
            .forEach { (action, moved) ->
                val event = MotionEvent.obtain(0, 0, action, cell.centerX(), cell.centerY() + moved, 0)
                keyboard.onTouchEvent(event)
                event.recycle()
            }
    }

    private fun ServiceHarness.pickFromSymbolPage(text: String) {
        panelActions().commit(text)
    }

    private fun backtickHelpcode() = shuangpin(
        0,
        "helpcode.shuangpin_helpcode" to true,
        "helpcode.shuangpin_helpcode_direct" to false,
        "helpcode.shuangpin_helpcode_trigger_backtick" to true
    )

    @Test
    fun aStoredSwipeSymbolIsTypedFromThePinyinKeyboard() {
        settingsPreferences().edit().putString("android.pinyin_swipe_symbols", "{\"q\":\"√\"}").commit()
        val harness = ServiceHarness()
        harness.swipeDown("q")
        assertEquals(listOf("√"), harness.committed)
    }

    @Test
    fun theSemicolonKeyTypesIngOnEveryLayoutThatNeedsIt() {
        for (layout in listOf(3, 4, 5)) {
            val harness = shuangpin(layout)
            harness.type("m")
            harness.tap(";")
            assertEquals("m;", harness.engine.raw())
            assertTrue(harness.committed.isEmpty())
        }
    }

    @Test
    fun layoutsWithoutASemicolonFinalKeepTheirKeys() {
        assertTrue(shuangpin(0).shownKeys().none { it.label == ";" })
    }

    @Test
    fun theSemicolonKeyIsOrdinaryPunctuationOutsideAComposition() {
        val harness = shuangpin(3)
        harness.tap(";")
        assertEquals(listOf("；"), harness.committed)
    }

    @Test
    fun aBacktickFromALongPressGuidesAHelpcode() {
        val harness = backtickHelpcode()
        harness.type("aa")
        harness.longPressPick("z", "`")
        harness.type("ek")
        assertEquals("aa`ek", harness.engine.raw())
        assertEquals("阿", harness.engine.candidates().first().text)
        assertTrue(harness.committed.isEmpty())
    }

    @Test
    fun aBacktickFromASwipeGuidesAHelpcodeToo() {
        val harness = backtickHelpcode()
        harness.type("aa")
        harness.swipeDown("z")
        assertEquals("aa`", harness.engine.raw())
        assertTrue(harness.committed.isEmpty())
    }

    @Test
    fun aSwipeTheEngineRefusesWhileComposingCommitsTheCandidateThenTheSymbol() {
        for ((letter, symbol) in listOf("a" to "@", "q" to "1", "m" to "？", "k" to "（")) {
            val harness = shuangpin(0)
            harness.type("ni")
            val first = harness.engine.candidates().first().text
            harness.swipeDown(letter)
            assertEquals("$first$symbol", harness.committed.joinToString(""))
            assertEquals("", harness.engine.raw())
        }
    }

    @Test
    fun aSwipeCommitsTheSameTextAsThePunctuationKey() {
        for ((mark, letter) in listOf('?' to "m", ';' to "b")) {
            val tapped = shuangpin(0)
            tapped.type("nihk")
            tapped.press(KeyAction.Punctuation(mark))
            val swiped = shuangpin(0)
            swiped.type("nihk")
            swiped.swipeDown(letter)
            assertEquals(tapped.committed.joinToString(""), swiped.committed.joinToString(""))
        }
    }

    @Test
    fun aSwipeAfterPickingPartOfThePhraseCommitsAllOfIt() {
        fun picked(finish: ServiceHarness.() -> Unit): String {
            val harness = shuangpin(0)
            harness.type("nihkuijp")
            harness.input.select(harness.engine.candidates().indexOfFirst { it.text == "你好" })
            assertTrue(harness.engine.composing())
            harness.finish()
            return harness.committed.joinToString("")
        }
        assertEquals(picked { press(KeyAction.Punctuation('?')) }, picked { swipeDown("m") })
    }

    @Test
    fun aQuickModeTakesTheDigitOnTheCornerAsItsCode() {
        val harness = ServiceHarness()
        assertTrue(harness.engine.enterMode('V'))
        harness.type("1")
        harness.swipeDown("q")
        assertEquals("v11", harness.engine.raw().lowercase())
        assertTrue(harness.committed.isEmpty())
    }

    @Test
    fun anAddressFieldKeepsTheLettersBeforeASwipedSymbol() {
        for ((letter, symbol) in listOf("a" to "@", "v" to ":")) {
            val harness = ServiceHarness(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            harness.type("ni")
            harness.swipeDown(letter)
            assertEquals("ni$symbol", harness.committed.joinToString(""))
        }
    }

    @Test
    fun aKeyWithNoSymbolStillTypesItsLetterWhileComposing() {
        settingsPreferences().edit().putString("android.pinyin_swipe_symbols", "{\"a\":\"\"}").commit()
        val harness = shuangpin(0)
        harness.type("ni")
        harness.swipeDown("a")
        assertEquals("nia", harness.engine.raw())
        assertTrue(harness.committed.isEmpty())
    }

    @Test
    fun aSlashFromTheSymbolPageClosesADirectHelpcode() {
        val harness = shuangpin(0, "helpcode.shuangpin_direct_helpcode" to true)
        harness.type("uiaa")
        harness.pickFromSymbolPage("/")
        assertEquals("uiaa/", harness.engine.raw())
        assertTrue(harness.committed.isEmpty())
    }

    @Test
    fun aFullWidthSymbolFromTheSymbolPageReachesTheEngineAsItsKey() {
        val harness = shuangpin(3)
        harness.type("m")
        harness.pickFromSymbolPage("；")
        assertEquals("m;", harness.engine.raw())
    }

    @Test
    fun aSymbolTheEngineRefusesIsStillPunctuation() {
        val harness = shuangpin(0)
        harness.type("ni")
        val first = harness.engine.candidates().first().text
        harness.pickFromSymbolPage("@")
        assertEquals("$first@", harness.committed.joinToString(""))
    }
}
