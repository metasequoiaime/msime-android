/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import app.msime.android.panels.PopupLayer
import app.msime.android.settings.SettingsStore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SlideKeyFaceTest {
    private val context = RuntimeEnvironment.getApplication()
    private val typed = mutableListOf<KeyAction>()
    private var bubbleLayer = PopupLayer(context)

    private fun bubbles(shown: Boolean) =
        SettingsStore(context).raw().edit().putBoolean("popup_on_key_press", shown).commit()

    private fun feedback(chosen: Int) =
        SettingsStore(context).raw().edit().putInt("android.swipe_symbol_feedback", chosen).commit()

    private fun keepsBubbleFromSlides(kept: Boolean) =
        SettingsStore(context).raw().edit().putBoolean("android.swipe_hides_key_popup", kept).commit()

    private fun pass(millis: Long) = ShadowLooper.idleMainLooper(millis, TimeUnit.MILLISECONDS)

    private fun keyboard(prepare: KeyboardView.() -> Unit = {}) = KeyboardView(context).apply {
        setLayout(KeyboardLayout.QWERTY)
        bubbleLayer = PopupLayer(this@SlideKeyFaceTest.context)
        setKeyPopup(KeyPopup(bubbleLayer))
        setListener(object : KeyboardView.Listener {
            override fun onKey(key: KeyboardLayouts.Key, action: Int) {
                typed.add(key.action)
            }

            override fun onHeightChanged() = Unit
        })
        prepare()
        measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun KeyboardView.cell(letter: Char): RectF {
        fun field(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }.get(this) as List<*>
        val keys = field("rows").flatMap { it as List<*> }
        val cells = field("keyRects").flatMap { it as List<*> }
        return cells[keys.indexOfFirst { (it as KeyboardLayouts.Key).action == KeyAction.Letter(letter) }] as RectF
    }

    private fun KeyboardView.touch(action: Int, letter: Char, down: Float = 0f) {
        val cell = cell(letter)
        val event = MotionEvent.obtain(0, SystemClock.uptimeMillis(), action, cell.centerX(), cell.top + 10f + down, 0)
        onTouchEvent(event)
        event.recycle()
    }

    private fun KeyboardView.slide(letter: Char, down: Float) {
        touch(MotionEvent.ACTION_DOWN, letter)
        touch(MotionEvent.ACTION_MOVE, letter, down)
    }

    private fun KeyboardView.frame(): List<String> = texts(this)

    private fun texts(view: View): List<String> {
        val drawn = ArrayList<String>()
        view.draw(object : Canvas(Bitmap.createBitmap(411, view.height, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        return drawn
    }

    private fun KeyboardView.after(millis: Int): List<String> {
        repeat(millis / FRAME) {
            ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(FRAME.toLong()))
            frame()
        }
        return frame()
    }

    private fun bubble(): List<String> {
        bubbleLayer.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY)
        )
        bubbleLayer.layout(0, 0, 411, 600)
        return (0 until bubbleLayer.childCount).map(bubbleLayer::getChildAt)
            .filter { it.visibility == View.VISIBLE }
            .flatMap(::texts)
    }

    @Test
    fun withBubblesOffTheLetterTurnsIntoItsSymbolAndComesBackAfterTyping() {
        bubbles(false)
        val view = keyboard()
        assertTrue("w" in view.frame())

        view.slide('w', 40f)
        val held = view.after(200)
        assertFalse("$held", "w" in held)
        assertTrue("$held", "2" in held)

        view.touch(MotionEvent.ACTION_UP, 'w', 40f)
        assertEquals(listOf<KeyAction>(KeyAction.Literal("2")), typed)
        assertTrue("w" in view.after(500))
    }

    private fun slideShows(chosen: Int, pressBubble: Boolean): Pair<List<String>, List<String>> {
        feedback(chosen)
        bubbles(pressBubble)
        keepsBubbleFromSlides(false)
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        assertEquals(if (pressBubble) listOf("w") else emptyList<String>(), bubble())
        view.touch(MotionEvent.ACTION_MOVE, 'w', 40f)
        val face = view.after(200).filter { it == "w" }
        val shown = face to bubble()
        view.touch(MotionEvent.ACTION_UP, 'w', 40f)
        assertEquals(KeyAction.Literal("2"), typed.last())
        return shown
    }

    @Test
    fun theBubbleAndTheKeyAreChosenApartFromThePressBubble() {
        val letter = listOf("w")
        for (pressBubble in listOf(true, false)) {
            assertEquals(letter to emptyList<String>(), slideShows(0, pressBubble))
            assertEquals(letter to listOf("2"), slideShows(1, pressBubble))
            assertEquals(emptyList<String>() to emptyList<String>(), slideShows(2, pressBubble))
            assertEquals(emptyList<String>() to listOf("2"), slideShows(3, pressBubble))
        }
    }

    @Test
    fun aSlideNeverShowsTheLetterBubbleAndATapStillDoes() {
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        assertEquals(emptyList<String>(), bubble())
        for (down in listOf(5f, 12f, 40f)) {
            view.touch(MotionEvent.ACTION_MOVE, 'w', down)
            pass(30)
            assertEquals("$down", emptyList<String>(), bubble())
        }
        view.touch(MotionEvent.ACTION_UP, 'w', 40f)
        assertEquals(emptyList<String>(), bubble())
        assertEquals(KeyAction.Literal("2"), typed.last())
        pass(200)

        view.touch(MotionEvent.ACTION_DOWN, 'w')
        view.touch(MotionEvent.ACTION_UP, 'w')
        assertEquals(listOf("w"), bubble())
        assertEquals(KeyAction.Letter('w'), typed.last())
    }

    @Test
    fun aLetterHeldStillShowsItsBubbleUntilTheSlideBegins() {
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        pass(60)
        assertEquals(listOf("w"), bubble())
        view.touch(MotionEvent.ACTION_MOVE, 'w', 5f)
        assertEquals(emptyList<String>(), bubble())
    }

    @Test
    fun aTapWhoseFingerRollsDownALittleStillShowsItsBubble() {
        for (wait in listOf(10L, 60L)) {
            val view = keyboard()
            view.touch(MotionEvent.ACTION_DOWN, 'w')
            pass(wait)
            view.touch(MotionEvent.ACTION_MOVE, 'w', 5f)
            view.touch(MotionEvent.ACTION_UP, 'w', 5f)
            assertEquals("$wait", listOf("w"), bubble())
            assertEquals(KeyAction.Letter('w'), typed.last())
        }
    }

    @Test
    fun aSlideGivenUpPastTheStartShowsNoLetterBubble() {
        val view = keyboard()
        view.slide('w', 18f)
        view.touch(MotionEvent.ACTION_UP, 'w', 18f)
        assertEquals(emptyList<String>(), bubble())
        assertEquals(KeyAction.Letter('w'), typed.last())
    }

    @Test
    fun tappingOnKeepsTheLastBubbleUntilTheNextOne() {
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        view.touch(MotionEvent.ACTION_DOWN, 'i')
        assertEquals(listOf("w"), bubble())
        pass(60)
        assertEquals(listOf("i"), bubble())
    }

    @Test
    fun aHeldBubbleStaysToBecomeTheSymbolWhenThatIsChosen() {
        feedback(1)
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        pass(60)
        view.touch(MotionEvent.ACTION_MOVE, 'w', 5f)
        assertEquals(listOf("w"), bubble())
        view.touch(MotionEvent.ACTION_MOVE, 'w', 40f)
        view.after(200)
        assertEquals(listOf("2"), bubble())
    }

    @Test
    fun theSymbolBubbleStillComesWithoutTheLetterBubbleBeforeIt() {
        feedback(1)
        val view = keyboard()
        view.slide('w', 6f)
        pass(60)
        assertEquals(emptyList<String>(), bubble())
        view.touch(MotionEvent.ACTION_MOVE, 'w', 40f)
        view.after(200)
        assertEquals(listOf("2"), bubble())
    }

    @Test
    fun aKeyThatCannotSlideShowsItsBubbleAtOnce() {
        val composing = keyboard { setSpelling(KeySpelling(composing = true, chinese = true)) }
        composing.touch(MotionEvent.ACTION_DOWN, 'w')
        assertEquals(listOf("w"), bubble())
    }

    @Test
    fun aHeldLetterStillOffersItsAlternativesAndSlidingOnlyPicksAmongThem() {
        feedback(3)
        val view = keyboard()
        view.touch(MotionEvent.ACTION_DOWN, 'w')
        view.touch(MotionEvent.ACTION_MOVE, 'w', 12f)
        ShadowLooper.idleMainLooper(SettingsStore(context).longPressDelay() + 50L, TimeUnit.MILLISECONDS)
        val offered = bubble()
        assertTrue("$offered", "2" in offered && "W" in offered)

        view.touch(MotionEvent.ACTION_MOVE, 'w', 40f)
        assertTrue("w" in view.after(500))
        assertEquals(offered, bubble())
        view.touch(MotionEvent.ACTION_UP, 'w', 40f)
        assertEquals(1, typed.size)
        assertTrue("w" in view.after(200))
    }

    @Test
    fun aQuickFlickStillShowsTheSymbolBeforeTheLetterReturns() {
        val view = keyboard()
        view.slide('w', 40f)
        view.touch(MotionEvent.ACTION_UP, 'w', 40f)

        assertFalse("w" in view.after(112))
        assertTrue("w" in view.after(500))
    }

    @Test
    fun aSlideThatStopsShortTypesTheLetterAndTheLetterReturns() {
        val view = keyboard()
        view.slide('w', 18f)
        assertTrue("w" in view.after(200))
        view.touch(MotionEvent.ACTION_UP, 'w', 18f)

        assertEquals(listOf<KeyAction>(KeyAction.Letter('w')), typed)
        assertEquals(keyboard().frame(), view.after(500))
    }

    @Test
    fun slidingBackBeforeLettingGoBringsTheLetterBackAndTypesIt() {
        val view = keyboard()
        view.slide('w', 40f)
        assertFalse("w" in view.after(200))

        view.touch(MotionEvent.ACTION_MOVE, 'w', 24f)
        assertFalse("w" in view.after(200))
        view.touch(MotionEvent.ACTION_MOVE, 'w', 4f)
        assertEquals(keyboard().frame(), view.after(500))
        view.touch(MotionEvent.ACTION_UP, 'w', 4f)

        assertEquals(listOf<KeyAction>(KeyAction.Letter('w')), typed)
    }

    @Test
    fun slidingBackTypesTheLetterWhicheverWayTheSlideIsShown() {
        for (chosen in 0..3) {
            feedback(chosen)
            val view = keyboard()
            view.slide('w', 40f)
            view.touch(MotionEvent.ACTION_MOVE, 'w', 4f)
            view.touch(MotionEvent.ACTION_UP, 'w', 4f)
        }
        assertEquals(List(4) { KeyAction.Letter('w') }, typed)
    }

    @Test
    fun aSlideThatTypesNoSymbolLeavesTheLetter() {
        val composing = keyboard { setSpelling(KeySpelling(composing = true, chinese = true)) }
        composing.slide('w', 40f)
        assertTrue("w" in composing.after(200))

        val blank = keyboard { setSwipeSymbols(SwipeTable(mapOf("w" to "")), true, false) }
        blank.slide('w', 40f)
        assertTrue("w" in blank.after(200))

        val upwards = keyboard()
        upwards.touch(MotionEvent.ACTION_DOWN, 's')
        upwards.touch(MotionEvent.ACTION_MOVE, 's', -40f)
        assertTrue("s" in upwards.after(200))
    }

    @Test
    fun slidingUpwardsWorksTheSameWhenThatIsTheChosenDirection() {
        SettingsStore(context).raw().edit()
            .putInt("swipe_symbol_direction", SettingsStore.SWIPE_SYMBOL_UP).commit()
        feedback(3)
        val view = keyboard()
        view.slide('s', -40f)
        assertFalse("s" in view.after(200))
        assertEquals(listOf("#"), bubble())
        view.touch(MotionEvent.ACTION_MOVE, 's', -4f)
        assertEquals(keyboard().frame(), view.after(500))
        view.touch(MotionEvent.ACTION_UP, 's', -4f)
        assertEquals(KeyAction.Letter('s'), typed.last())

        view.slide('s', -40f)
        view.touch(MotionEvent.ACTION_UP, 's', -40f)
        assertEquals(KeyAction.Literal("#"), typed.last())
        view.after(500)

        view.slide('s', 40f)
        assertTrue("s" in view.after(200))
    }

    @Test
    fun theNextSlideTakesTheLingeringBubbleToItsOwnKey() {
        bubbles(false)
        feedback(1)
        val view = keyboard()
        view.slide('w', 40f)
        view.after(200)
        view.touch(MotionEvent.ACTION_UP, 'w', 40f)
        val before = bubbleAt()

        view.slide('i', 18f)
        assertTrue("$before ${bubbleAt()}", bubbleAt() > before + 100)
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        view.after(200)
        assertTrue("i" in bubble())
    }

    private fun bubbleAt(): Int {
        bubble()
        return (0 until bubbleLayer.childCount).map(bubbleLayer::getChildAt)
            .first { it.visibility == View.VISIBLE }.left
    }

    @Test
    fun aLetterCutShortByTheNextKeyTypesTheLetterAndComesBack() {
        val view = keyboard()
        view.slide('w', 40f)
        view.after(200)
        view.touch(MotionEvent.ACTION_DOWN, 'i')
        assertEquals(listOf<KeyAction>(KeyAction.Letter('w')), typed)
        assertTrue("w" in view.after(500))
    }

    @Test
    fun aGestureTakenAwayPutsTheLetterBack() {
        val view = keyboard()
        view.slide('w', 40f)
        view.after(200)
        view.touch(MotionEvent.ACTION_CANCEL, 'w', 40f)
        assertTrue("w" in view.after(500))
        assertTrue(typed.isEmpty())
    }

    private companion object {
        const val FRAME = 8
    }
}
