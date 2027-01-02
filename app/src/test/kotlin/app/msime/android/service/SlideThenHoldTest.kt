/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import app.msime.android.editor.Editors
import app.msime.android.editor.TextEditorModel
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SlideThenHoldTest {
    private companion object {
        const val PAST_THE_SLOP = 40f
        const val HELD_MS = 800L
    }

    private class Press(val keyboard: KeyboardView, val x: Float, val y: Float) {
        private fun send(action: Int, dx: Float, dy: Float) {
            val event = MotionEvent.obtain(0, 0, action, x + dx, y + dy, 0)
            keyboard.onTouchEvent(event)
            event.recycle()
        }

        fun down() = send(MotionEvent.ACTION_DOWN, 0f, 0f)

        fun move(dx: Float, dy: Float = 0f) = send(MotionEvent.ACTION_MOVE, dx, dy)

        fun up(dx: Float = 0f, dy: Float = 0f) = send(MotionEvent.ACTION_UP, dx, dy)
    }

    private fun press(field: TextEditorModel, wanted: KeyAction): Press {
        val keyboard = ServiceHarness(editor = field).keyboardView
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        fun rows(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(keyboard) as List<*>
        val cell = rows("rows").indices.firstNotNullOf { r ->
            val column = (rows("rows")[r] as List<*>).indexOfFirst { (it as KeyboardLayouts.Key).action == wanted }
            if (column < 0) null else (rows("keyRects")[r] as List<*>)[column] as RectF
        }
        return Press(keyboard, cell.centerX(), cell.centerY()).also { it.down() }
    }

    private fun hold() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(HELD_MS))

    @Test
    fun holdingAfterSlidingDeleteLeftDeletesNothingMoreThanTheSlide() {
        val field = Editors.direct("一二三四五六")
        val delete = press(field, KeyAction.Delete)

        delete.move(-PAST_THE_SLOP)
        hold()
        delete.up(-PAST_THE_SLOP)

        assertEquals("一二三", field.text)
    }

    @Test
    fun slidingBackAndHoldingDeletesNoMore() {
        val field = Editors.direct("abcdef")
        val delete = press(field, KeyAction.Delete)

        delete.move(-PAST_THE_SLOP)
        delete.move(0f)
        hold()
        delete.up()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun holdingAfterSwipingDeleteUpDoesNotStartRepeating() {
        val field = Editors.direct("abcdef")
        val delete = press(field, KeyAction.Delete)

        delete.move(0f, -PAST_THE_SLOP)
        hold()
        assertEquals("abcdef", field.text)
        delete.up(0f, -PAST_THE_SLOP)

        assertEquals("", field.text)
    }

    @Test
    fun holdingAfterSlidingTheSpaceBarOnlyMovesTheCursor() {
        val field = Editors.direct("abcdef")
        val space = press(field, KeyAction.Space)

        space.move(-PAST_THE_SLOP)
        val reached = field.selectionEnd
        hold()
        space.up(-PAST_THE_SLOP)

        assertEquals("abcdef", field.text)
        assertEquals(4, reached)
        assertEquals(reached, field.selectionEnd)
    }
}
