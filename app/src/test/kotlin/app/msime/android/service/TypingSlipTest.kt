/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import app.msime.android.editor.Editors
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class TypingSlipTest {
    private val field = Editors.direct("")
    private val harness = ServiceHarness(editor = field)
    private val view: KeyboardView = harness.keyboardView.also {
        it.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun read(name: String) =
        KeyboardView::class.java.getDeclaredField(name).also { it.isAccessible = true }.get(view) as List<*>

    private fun cell(action: KeyAction): RectF {
        val rows = read("rows").map { it as List<*> }
        val row = rows.indexOfFirst { line -> line.any { (it as KeyboardLayouts.Key).action == action } }
        val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == action }
        return (read("keyRects")[row] as List<*>)[column] as RectF
    }

    private fun letter(char: Char) = cell(KeyAction.Letter(char))

    private fun send(action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun stroke(from: RectF, dx: Float = 0f, dy: Float = 0f) {
        send(MotionEvent.ACTION_DOWN, from.centerX(), from.centerY())
        send(MotionEvent.ACTION_MOVE, from.centerX() + dx, from.centerY() + dy)
        send(MotionEvent.ACTION_UP, from.centerX() + dx, from.centerY() + dy)
    }

    private fun tap(x: Float, y: Float) {
        send(MotionEvent.ACTION_DOWN, x, y)
        send(MotionEvent.ACTION_UP, x, y)
    }

    private fun secondFinger(x: Float, y: Float) {
        val pointers = Array(2) { index -> MotionEvent.PointerProperties().also { it.id = index } }
        val places = Array(2) {
            MotionEvent.PointerCoords().also { place ->
                place.x = x
                place.y = y
            }
        }
        val event = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2, pointers, places, 0, 0, 1f, 1f, 0, 0, 0, 0
        )
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun hold() = shadowOf(Looper.getMainLooper()).idleFor(1000, TimeUnit.MILLISECONDS)

    @Test
    fun aSmallDownwardSlipStillTypesTheLetter() {
        stroke(letter('s'), dy = 22f)

        assertEquals("s", harness.engine.raw())
        assertEquals("", field.text.filterNot { it == 's' })
    }

    @Test
    fun aSlantingDragIsNotASymbol() {
        stroke(letter('s'), dx = 22f, dy = 36f)

        assertEquals("s", harness.engine.raw())
    }

    @Test
    fun aClearlyDownwardSwipeStillTypesTheSymbol() {
        stroke(letter('s'), dx = 6f, dy = 40f)

        assertFalse(harness.engine.composing())
        assertEquals(1, field.text.length)
        assertFalse(field.text == "s")
    }

    @Test
    fun aSecondFingerEndsTheFirstKeyAsATap() {
        val s = letter('s')
        send(MotionEvent.ACTION_DOWN, s.centerX(), s.centerY())
        send(MotionEvent.ACTION_MOVE, s.centerX(), s.centerY() + 40f)

        val h = letter('h')
        secondFinger(h.centerX(), h.centerY())

        assertEquals("s", harness.engine.raw().take(1))
    }

    @Test
    fun holdingSpaceMovesTheCursorAndTypesNothing() {
        val space = cell(KeyAction.Space)

        send(MotionEvent.ACTION_DOWN, space.centerX(), space.centerY())
        hold()
        send(MotionEvent.ACTION_UP, space.centerX(), space.centerY())

        assertEquals("", field.text)
    }

    @Test
    fun aSpaceThatSlidTooLittleToMoveTheCursorIsStillASpace() {
        stroke(cell(KeyAction.Space), dx = 20f)

        assertEquals(" ", field.text)
    }

    @Test
    fun aSpaceThatRestsAfterSlidingIsNotASpace() {
        val space = cell(KeyAction.Space)

        send(MotionEvent.ACTION_DOWN, space.centerX(), space.centerY())
        send(MotionEvent.ACTION_MOVE, space.centerX() + 20f, space.centerY())
        hold()
        send(MotionEvent.ACTION_UP, space.centerX() + 20f, space.centerY())

        assertEquals("", field.text)
    }

    @Test
    fun aTouchJustUnderALetterIsThatLetterAndNotTheBottomRow() {
        val c = letter('c')
        val space = cell(KeyAction.Space)

        tap(c.centerX(), space.top + 2f)

        assertEquals("c", harness.engine.raw())
    }

    @Test
    fun theMiddleOfTheSpaceBarIsStillTheSpaceBar() {
        val space = cell(KeyAction.Space)

        tap(space.centerX(), space.centerY())

        assertEquals(" ", field.text)
    }

    @Test
    fun aShakyDeleteWhileSpellingTakesOneLetter() {
        harness.type("nihao")

        stroke(cell(KeyAction.Delete), dx = -25f, dy = 6f)

        assertEquals("niha", harness.engine.raw())
    }

    @Test
    fun aClearLeftSwipeTakesAsManyLettersAsItIsLong() {
        harness.type("nihao")

        stroke(cell(KeyAction.Delete), dx = -45f, dy = 6f)

        assertEquals("ni", harness.engine.raw())
    }

    private fun strip(dx: Float, fromBottom: Float) {
        val root = harness.rootView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.AT_MOST)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val bar = harness.candidateStrip
        bar.draw(Canvas())
        val strip = bar.parent as View
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 0, action, dx, strip.height - fromBottom, 0)
            strip.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun typeAndRest(millis: Long) {
        harness.type("n")
        stroke(letter('i'))
        shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    }

    @Test
    fun theFootOfTheCandidateStripBelongsToTheFirstLetterRowWhileTyping() {
        typeAndRest(200)

        strip(20f, fromBottom = 3f)

        assertEquals("niq", harness.engine.raw())
    }

    @Test
    fun theFootOfTheCandidateStripPicksAfterAPause() {
        typeAndRest(300)
        val first = harness.engine.candidates().first().text

        strip(20f, fromBottom = 3f)

        assertEquals(first, field.text)
    }

    @Test
    fun theCandidatesThemselvesAreStillPicked() {
        harness.type("ni")
        val first = harness.engine.candidates().first().text

        strip(20f, fromBottom = 26f)

        assertEquals(first, field.text)
    }
}
