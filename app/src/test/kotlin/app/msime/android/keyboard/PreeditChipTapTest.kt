/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View.MeasureSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val SPELLING = "ni'hao"
private const val NUDGE = 0.2f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class PreeditChipTapTest {
    private val tapped = mutableListOf<Int>()
    private val chip = PreeditChip(RuntimeEnvironment.getApplication()).also { it.onTap = tapped::add }

    private fun show(caret: Int?) {
        chip.setText(SPELLING, caret)
        chip.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
        chip.layout(0, 0, chip.measuredWidth, chip.measuredHeight)
    }

    private fun drawnCaretAt(position: Int): Float {
        show(position)
        var middle: Float? = null
        val canvas = object : Canvas() {
            override fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) {
                middle = (l + r) / 2f
            }
        }
        chip.draw(canvas)
        return checkNotNull(middle)
    }

    private fun carets(): List<Float> = (0..SPELLING.length).map(::drawnCaretAt)

    private fun touch(action: Int, x: Float): Boolean {
        val event = MotionEvent.obtain(0L, 0L, action, x, chip.height / 2f, 0)
        return chip.dispatchTouchEvent(event).also { event.recycle() }
    }

    private fun tap(x: Float): Int {
        tapped.clear()
        touch(MotionEvent.ACTION_DOWN, x)
        touch(MotionEvent.ACTION_UP, x)
        return tapped.single()
    }

    @Test
    fun theReadingTakesOnlyTheRoomItNeedsAndNeverMoreThanItIsGiven() {
        fun width(text: String): Int {
            chip.setText(text)
            chip.measure(MeasureSpec.makeMeasureSpec(1080, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED)
            return chip.measuredWidth
        }

        assertTrue(width("ni") < width("ni'hao"))
        assertTrue(width("ni'hao") < 540)
        assertEquals(1080, width("ni'hao".repeat(300)))
    }

    @Test
    fun aTapOnADrawnCaretPositionReportsThatPosition() {
        val carets = carets()
        show(0)

        assertEquals((0..SPELLING.length).toList(), carets.map(::tap))
    }

    @Test
    fun betweenTwoPositionsTheNearerOneWinsOnEitherSideOfTheMiddle() {
        val carets = carets()
        show(0)

        carets.zipWithNext().forEachIndexed { index, (left, right) ->
            val middle = (left + right) / 2f
            assertEquals("left of the middle after $index", index, tap(middle - NUDGE))
            assertEquals("right of the middle after $index", index + 1, tap(middle + NUDGE))
        }
    }

    @Test
    fun thePaddingBeforeAndAfterTheTextBelongsToTheEnds() {
        show(3)

        assertEquals(0, tap(0f))
        assertEquals(SPELLING.length, tap(chip.width - 1f))
    }

    @Test
    fun nothingIsReportedUntilTheFingerLifts() {
        show(3)

        touch(MotionEvent.ACTION_DOWN, chip.width - 1f)
        touch(MotionEvent.ACTION_MOVE, chip.width - 1f)
        touch(MotionEvent.ACTION_CANCEL, chip.width - 1f)

        assertEquals(emptyList<Int>(), tapped)
    }

    @Test
    fun aReadingWithoutACaretDoesNotTakeTheTouch() {
        show(null)

        assertFalse(touch(MotionEvent.ACTION_DOWN, chip.width / 2f))
        touch(MotionEvent.ACTION_UP, chip.width / 2f)
        assertEquals(emptyList<Int>(), tapped)
    }

    @Test
    fun aHiddenCaretCanStillBePlaced() {
        show(0)
        chip.setText(SPELLING, null, placeable = true)
        assertEquals(SPELLING.length, tap(chip.width - 1f))
    }
}
