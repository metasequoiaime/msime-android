/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import app.msime.android.editor.EditorModel
import app.msime.android.editor.Editors
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardLayout
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SpokenNode
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val HELD = 1000L
private const val WINDOW_ABOVE_KEY = 26f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class DeleteSlideClearTest {
    private class Finger(val harness: ServiceHarness) {
        val view: KeyboardView = harness.keyboardView.also {
            it.measure(
                View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
        }
        private val key = cell()

        private fun read(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(view)

        private fun cell(): RectF {
            val rows = (read("rows") as List<*>).map { it as List<*> }
            val row = rows.indexOfFirst { line ->
                line.any { (it as KeyboardLayouts.Key).action == KeyAction.Delete }
            }
            val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == KeyAction.Delete }
            return ((read("keyRects") as List<*>)[row] as List<*>)[column] as RectF
        }

        @Suppress("UNCHECKED_CAST")
        fun clearAction(): () -> Unit {
            val method = KeyboardView::class.java.getDeclaredMethod("spokenKeys").also { it.isAccessible = true }
            val nodes = method.invoke(view) as List<SpokenNode>
            return nodes.flatMap { it.actions }.single { it.first == "清空" }.second
        }

        val shown: Boolean get() = (read("keyPopup") as KeyPopup).isClearShowing

        private fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(0, 0, action, x, y, 0)
            view.onTouchEvent(event)
            event.recycle()
        }

        fun down() = send(MotionEvent.ACTION_DOWN, key.centerX(), key.centerY())

        fun hold(millis: Long = HELD) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)

        fun toWindow() = send(MotionEvent.ACTION_MOVE, key.centerX() - 20f, key.top - WINDOW_ABOVE_KEY)

        fun back() = send(MotionEvent.ACTION_MOVE, key.centerX(), key.centerY())

        fun raise(by: Float) = send(MotionEvent.ACTION_MOVE, key.centerX(), key.centerY() - by)

        fun slide(by: Float, raised: Float = 0f) =
            send(MotionEvent.ACTION_MOVE, key.centerX() - by, key.centerY() - raised)

        fun farAway() = send(MotionEvent.ACTION_MOVE, key.centerX() - 100f, -200f)

        fun up() = send(MotionEvent.ACTION_UP, key.centerX(), key.top - WINDOW_ABOVE_KEY)

        fun upBelow(by: Float) = send(MotionEvent.ACTION_UP, key.centerX(), key.centerY() + by)

        fun cancel() = send(MotionEvent.ACTION_CANCEL, key.centerX(), key.top - WINDOW_ABOVE_KEY)

        fun secondFinger() {
            val pointers = Array(2) { index -> MotionEvent.PointerProperties().also { it.id = index } }
            val places = Array(2) {
                MotionEvent.PointerCoords().also { place ->
                    place.x = 20f
                    place.y = 20f
                }
            }
            val event = MotionEvent.obtain(
                0, 0, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, pointers, places, 0, 0, 1f, 1f, 0, 0, 0, 0
            )
            view.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun finger(field: EditorModel) = Finger(ServiceHarness(editor = field))

    private fun slideClear(finger: Finger) {
        finger.down()
        finger.hold()
        finger.toWindow()
        finger.up()
    }

    @Test
    fun holdingDeleteOverTextOpensTheWindow() {
        val finger = finger(Editors.direct("x".repeat(200)))

        finger.down()
        assertFalse(finger.shown)
        finger.hold()

        assertTrue(finger.shown)
    }

    @Test
    fun releasingOnTheWindowClearsWhatIsBeforeTheCursorAndKeepsTheRest() {
        val field = Editors.direct("x".repeat(100) + "y".repeat(100), at = 100)

        slideClear(finger(field))

        assertEquals("y".repeat(100), field.text)
    }

    @Test
    fun aCursorAtTheStartOpensNoWindow() {
        val field = Editors.direct("abcdef", at = 0)
        val finger = finger(field)

        finger.down()
        finger.hold()
        assertFalse(finger.shown)
        finger.raise(40f)
        finger.up()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun aVeryLongTextIsClearedUpToTheCursor() {
        val field = Editors.direct("字".repeat(15000) + "后".repeat(15000), at = 15000)

        slideClear(finger(field))

        assertEquals("后".repeat(15000), field.text)
    }

    @Test
    fun aSelectionGoesWithWhatIsBeforeIt() {
        val field = Editors.direct("x".repeat(100))
        val finger = finger(field)
        field.select(10, 40)

        slideClear(finger)

        assertEquals("x".repeat(60), field.text)
    }

    @Test
    fun aFlickUpClearsWithoutHoldingFirst() {
        val field = Editors.direct("abcdef")
        val finger = finger(field)

        finger.down()
        finger.raise(40f)
        assertTrue(finger.shown)
        finger.up()

        assertFalse(finger.shown)
        assertEquals("", field.text)
    }

    @Test
    fun aShortFlickOpensTheWindowAndDeletesNothing() {
        val field = Editors.direct("abcdef")
        val finger = finger(field)

        finger.down()
        finger.raise(14f)
        assertTrue(finger.shown)
        finger.hold(3000)
        assertTrue(finger.shown)
        finger.up()

        assertFalse(finger.shown)
        assertEquals("abcdef", field.text)
    }

    @Test
    fun aFlickTurnsRedOnlyPastItsOwnDistance() {
        val field = Editors.direct("abcdef")
        val finger = finger(field)

        finger.down()
        finger.raise(20f)
        finger.raise(35f)
        finger.up()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun aRiseShorterThanTheWindowStillDeletesOneCharacter() {
        val field = Editors.direct("abcdef")
        val finger = finger(field)

        finger.down()
        finger.raise(11f)
        assertFalse(finger.shown)
        finger.up()

        assertEquals("abcde", field.text)
    }

    @Test
    fun aRedFlickHoldsThroughASlipAndLetsGoFurtherDown() {
        val kept = Editors.direct("abcdef")
        val first = finger(kept)
        first.down()
        first.raise(40f)
        first.raise(23f)
        first.up()
        assertEquals("abcdef", kept.text)

        val cleared = Editors.direct("abcdef")
        val second = finger(cleared)
        second.down()
        second.raise(40f)
        second.raise(25f)
        second.up()
        assertEquals("", cleared.text)
    }

    @Test
    fun slidingUpBeforeTheHoldIsOverStillOpensTheWindow() {
        val field = Editors.direct("abcdef")
        val finger = finger(field)

        finger.down()
        finger.toWindow()
        finger.hold()

        assertTrue(finger.shown)
        assertEquals("abcdef", field.text)
        finger.up()
        assertEquals("", field.text)
    }

    @Test
    fun releasingAfterSlidingBackOffTheWindowClearsNothingFurther() {
        val field = Editors.direct("x".repeat(200))
        field.select(199, 200)
        val finger = finger(field)
        finger.down()
        finger.hold()
        finger.toWindow()
        val left = field.text
        finger.hold()
        finger.back()
        finger.hold()
        finger.up()

        assertTrue("${left.length}", left.length in 1..199)
        assertEquals(left, field.text)
    }

    @Test
    fun releasingWithoutSlidingKeepsWhatTheRepeatLeft() {
        val field = Editors.direct("x".repeat(200))
        field.select(199, 200)
        val finger = finger(field)
        finger.down()
        finger.hold()
        val left = field.text

        finger.up()

        assertTrue("${left.length}", left.length in 1..199)
        assertEquals(left, field.text)
        assertFalse(finger.shown)
    }

    @Test
    fun aCancelledTouchClearsNothing() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()
        finger.toWindow()
        val left = field.text

        finger.cancel()
        finger.hold()

        assertTrue(left.isNotEmpty())
        assertEquals(left, field.text)
        assertFalse(finger.shown)
    }

    @Test
    fun aSecondFingerClearsNothing() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()
        finger.toWindow()
        val left = field.text

        finger.secondFinger()
        finger.up()

        assertTrue(left.isNotEmpty())
        assertEquals(left, field.text)
    }

    @Test
    fun anEmptyFieldOpensNoWindow() {
        val finger = finger(Editors.direct(""))

        finger.down()
        finger.hold()

        assertFalse(finger.shown)
    }

    @Test
    fun clearingWhileSpellingLeavesTheTextAlone() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("nihaoshijie")
        val finger = Finger(harness)

        finger.down()
        finger.toWindow()
        finger.hold()
        assertTrue(finger.shown)
        finger.up()

        assertFalse(harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun aRepeatThatEndsTheSpellingCannotGoOnToClearTheText() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("ni")
        val finger = Finger(harness)

        finger.down()
        finger.hold(3000)
        finger.toWindow()
        finger.up()

        assertFalse(finger.shown)
        assertEquals("正文", field.text)
    }

    @Test
    fun aPartlyPickedLineIsDroppedWithItsLettersAndNothingElse() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("nihaoshijie")
        harness.input.select(harness.engine.candidates().indexOfFirst { it.text == "你好" })
        assertTrue(harness.engine.composing())

        slideClear(Finger(harness))

        assertFalse(harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun aKeyboardThatChangesUnderTheFingerClearsNothing() {
        val field = Editors.direct("x".repeat(200))
        val harness = ServiceHarness(editor = field)
        val finger = Finger(harness)
        finger.down()
        finger.hold()
        finger.toWindow()
        val left = field.text

        finger.view.setLayout(KeyboardLayout.QWERTY)
        finger.up()

        assertTrue(left.isNotEmpty())
        assertEquals(left, field.text)
        assertFalse(finger.shown)
    }

    @Test
    fun aFieldThatTakesKeysOnlyOpensNoWindow() {
        val finger = Finger(ServiceHarness(InputType.TYPE_NULL, Editors.direct("abcdef")))

        finger.down()
        finger.hold(120 + HELD)

        assertFalse(finger.shown)
    }

    @Test
    fun aScreenReaderCanClearFromTheDeleteKey() {
        val field = Editors.direct("abcdef", at = 3)
        val finger = finger(field)

        finger.clearAction().invoke()

        assertEquals("def", field.text)
    }

    @Test
    fun slidingUpAfterTheWindowIsThereChoosesAtOnce() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()

        finger.raise(14f)
        finger.up()

        assertEquals("", field.text)
    }

    @Test
    fun slidingUpAnywhereChoosesEvenPastTheTopOfTheKeyboard() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()

        finger.farAway()
        finger.up()

        assertEquals("", field.text)
    }

    @Test
    fun slidingLeftAfterTheHoldPutsTheWindowAwayAndDeletesOneByOne() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.hold()
        assertTrue(finger.shown)
        assertEquals("一二三四五六", field.text)

        finger.slide(26f)
        assertFalse(finger.shown)
        assertEquals("一二三四", field.text)
        finger.slide(26f, raised = 60f)
        finger.up()

        assertEquals("一二三四", field.text)
    }

    @Test
    fun oncePointedUpTheSlideNeverTurnsIntoDeletingOneByOne() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.hold()
        finger.slide(6f, raised = 20f)
        finger.slide(80f)
        assertEquals("一二三四五六", field.text)
        finger.cancel()

        assertEquals("一二三四五六", field.text)
    }

    @Test
    fun theSlideStillDeletesAfterAClearWasTakenBack() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        slideClear(finger)
        assertEquals("", field.text)
        finger.down()
        finger.raise(-40f)
        finger.upBelow(40f)
        assertEquals("一二三四五六", field.text)

        finger.down()
        finger.hold()
        finger.slide(26f)
        finger.upBelow(0f)

        assertEquals("一二三四", field.text)
    }

    @Test
    fun driftingLeftWhileTheRepeatRunsLeavesItRunning() {
        val field = Editors.direct("x".repeat(200))
        field.select(199, 200)
        val finger = finger(field)
        finger.down()
        finger.hold()
        finger.slide(30f)
        val drifted = field.text.length
        finger.hold()

        assertTrue("$drifted", drifted in 2..199)
        assertTrue(field.text, field.text.length < drifted)
        finger.up()
    }

    @Test
    fun aSmallRiseChoosesNothingButStopsTheRepeatForGood() {
        val field = Editors.direct("x".repeat(200))
        field.select(199, 200)
        val finger = finger(field)
        finger.down()
        finger.hold()

        finger.raise(10f)
        val left = field.text
        finger.hold()
        finger.back()
        finger.hold()
        finger.up()

        assertTrue("${left.length}", left.length in 1..199)
        assertEquals(left, field.text)
    }

    private fun leftAfterSlidingDown(by: Float): Int {
        val field = Editors.direct("x".repeat(20))
        val finger = finger(field)
        finger.down()
        finger.raise(-by)
        finger.upBelow(by)
        return field.text.length
    }

    @Test
    fun slidingDownWithNothingToTakeBackDeletesNothing() {
        assertEquals(20, leftAfterSlidingDown(40f))
    }

    @Test
    fun aTapThatDriftsDownStillDeletes() {
        assertEquals(19, leftAfterSlidingDown(20f))
    }

    @Test
    fun theChoiceHoldsThroughASmallSlipBack() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()

        finger.raise(20f)
        finger.raise(10f)
        finger.up()

        assertEquals("", field.text)
    }

    @Test
    fun slidingAllTheWayBackDownGivesUpTheChoice() {
        val field = Editors.direct("x".repeat(200))
        val finger = finger(field)
        finger.down()
        finger.hold()

        finger.raise(20f)
        val left = field.text
        finger.raise(5f)
        finger.up()

        assertTrue(left.isNotEmpty())
        assertEquals(left, field.text)
    }

    @Test
    fun theWindowStaysWhileTheFingerStaysEvenOverAnEmptiedField() {
        val field = Editors.direct("abc")
        field.select(1, 3)
        val finger = finger(field)

        finger.down()
        finger.hold(3000)

        assertEquals("", field.text)
        assertTrue(finger.shown)
        finger.up()
        assertFalse(finger.shown)
    }

    @Test
    fun theWindowStaysAfterTheRepeatEndsTheSpellingAndChoosingItKeepsTheText() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("ni")
        val finger = Finger(harness)

        finger.down()
        finger.hold(3000)
        assertTrue(finger.shown)
        finger.raise(30f)
        finger.up()

        assertFalse(harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun theRepeatStartsSlowlyEnoughToSlideUp() {
        val field = Editors.direct("x".repeat(200))
        field.select(199, 200)
        val finger = finger(field)

        finger.down()
        finger.hold(900)
        val early = 200 - field.text.length
        finger.hold(1000)
        val later = 200 - early - field.text.length

        assertTrue("$early", early in 3..6)
        assertTrue("$later", later >= 14)
    }
}
