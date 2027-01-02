/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class TwoThumbTest {
    private class Finger(val id: Int, var x: Float, var y: Float)

    private val typed = mutableListOf<Pair<KeyAction, Int>>()
    private val down = mutableListOf<Finger>()
    private var cursorMoves = true
    private var holdsSpace = true
    private var movesCursor = true
    private val keyboard = KeyboardView(RuntimeEnvironment.getApplication()).apply {
        setLayout(KeyboardLayout.QWERTY)
        setListener(object : KeyboardView.Listener {
            override fun onKey(key: KeyboardLayouts.Key, action: Int) {
                typed.add(key.action to action)
            }

            override fun cursorMoved() = cursorMoves

            override fun movesCursor() = movesCursor

            override fun holdsSpace() = movesCursor && holdsSpace

            override fun onHeightChanged() = Unit
        })
        measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun place(wanted: KeyAction): RectF {
        fun field(name: String): Any? = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(keyboard)
        val rows = field("rows") as List<*>
        val rects = field("keyRects") as List<*>
        rows.forEachIndexed { r, row ->
            (row as List<*>).forEachIndexed { c, key ->
                if ((key as KeyboardLayouts.Key).action == wanted) return (rects[r] as List<*>)[c] as RectF
            }
        }
        error("no key $wanted")
    }

    private fun send(action: Int, finger: Finger) {
        val properties = Array(down.size) { i ->
            MotionEvent.PointerProperties().also { it.id = down[i].id }
        }
        val coordinates = Array(down.size) { i ->
            MotionEvent.PointerCoords().also {
                it.x = down[i].x
                it.y = down[i].y
            }
        }
        val masked = action or (down.indexOf(finger) shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val event = MotionEvent.obtain(0, 0, masked, down.size, properties, coordinates, 0, 0, 1f, 1f, 0, 0, 0, 0)
        keyboard.onTouchEvent(event)
        event.recycle()
    }

    private fun press(action: KeyAction): Finger {
        val key = place(action)
        val id = (0..9).first { candidate -> down.none { it.id == candidate } }
        val finger = Finger(id, key.centerX(), key.centerY())
        down.add(finger)
        send(if (down.size == 1) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_POINTER_DOWN, finger)
        return finger
    }

    private fun move(finger: Finger, dx: Float, dy: Float) {
        finger.x += dx
        finger.y += dy
        send(MotionEvent.ACTION_MOVE, finger)
    }

    private fun lift(finger: Finger) {
        send(if (down.size == 1) MotionEvent.ACTION_UP else MotionEvent.ACTION_POINTER_UP, finger)
        down.remove(finger)
    }

    private fun hold(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    private fun letter(char: Char) = KeyAction.Letter(char)

    private fun tapped(vararg actions: KeyAction) = actions.map { it to KeyboardLayouts.ACTION_TAP }

    @Test
    fun aSecondThumbBeforeTheFirstLiftsTypesBothInPressOrder() {
        val first = press(letter('n'))
        val second = press(letter('i'))
        lift(first)
        move(second, 1f, 1f)
        lift(second)
        assertEquals(tapped(letter('n'), letter('i')), typed)
    }

    @Test
    fun aSecondThumbThatNeverMovesTypesBoth() {
        val first = press(letter('n'))
        val second = press(letter('i'))
        lift(first)
        lift(second)
        assertEquals(tapped(letter('n'), letter('i')), typed)
    }

    @Test
    fun aLetterThatMovesAfterSpaceLiftsStillTypesBoth() {
        val space = press(KeyAction.Space)
        val next = press(letter('h'))
        lift(space)
        move(next, 2f, 2f)
        lift(next)
        assertEquals(tapped(KeyAction.Space, letter('h')), typed)
    }

    @Test
    fun theSecondThumbLiftingFirstKeepsThePressOrder() {
        val first = press(letter('n'))
        val second = press(letter('i'))
        lift(second)
        lift(first)
        assertEquals(tapped(letter('n'), letter('i')), typed)
    }

    @Test
    fun aHeldSpaceIsTypedBeforeTheNextLetter() {
        val space = press(KeyAction.Space)
        val next = press(letter('a'))
        lift(space)
        lift(next)
        assertEquals(tapped(KeyAction.Space, letter('a')), typed)
    }

    @Test
    fun aFingerArrivingAfterALongPressAddsOnlyItsOwnKey() {
        val held = press(KeyAction.Space)
        hold(1000)
        val next = press(letter('a'))
        lift(held)
        lift(next)
        hold(1000)
        assertEquals(
            listOf(KeyAction.Space to KeyboardLayouts.ACTION_LONG_PRESS) + tapped(letter('a')),
            typed
        )
    }

    @Test
    fun aFingerArrivingMidSwipeEndsTheFirstKeyAsATap() {
        val swiping = press(letter('q'))
        move(swiping, 0f, 40f)
        val next = press(letter('a'))
        move(swiping, 0f, 10f)
        lift(swiping)
        lift(next)
        assertEquals(tapped(letter('q'), letter('a')), typed)
    }

    @Test
    fun aFingerArrivingWhileDeleteRepeatsStopsTheRepeat() {
        val delete = press(KeyAction.Delete)
        hold(500)
        val repeats = typed.size
        val next = press(letter('a'))
        hold(200)
        lift(next)
        lift(delete)
        hold(500)
        assertEquals(true, repeats > 1)
        assertEquals(tapped(*Array(repeats) { KeyAction.Delete }, letter('a')), typed)
    }

    @Test
    fun aFingerArrivingWhileSpaceMovesTheCursorTypesNoSpace() {
        val space = press(KeyAction.Space)
        move(space, 50f, 0f)
        val steps = typed.size
        val next = press(letter('a'))
        move(space, 50f, 0f)
        lift(space)
        lift(next)
        assertEquals(true, steps > 0)
        assertEquals(List(steps) { KeyAction.Space to KeyboardLayouts.ACTION_SWIPE_RIGHT }, typed.take(steps))
        assertEquals(tapped(letter('a')), typed.drop(steps))
    }

    private fun words(): List<String> {
        val drawn = mutableListOf<String>()
        keyboard.draw(object : Canvas(Bitmap.createBitmap(411, 400, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        return drawn
    }

    @Test
    fun slidingOffTheSpaceBarEmptiesTheKeysAndTheWholeKeyboardMovesTheCursor() {
        val space = press(KeyAction.Space)
        assertEquals(true, "q" in words())

        move(space, 40f, 0f)
        hold(400)
        assertEquals(emptyList<String>(), words())
        val other = press(letter('a'))
        lift(other)
        move(space, 0f, -60f)
        move(space, 0f, 60f)
        move(space, -40f, 0f)
        lift(space)
        hold(400)

        val moves = typed.map { it.second }
        assertEquals(listOf(KeyAction.Space), typed.map { it.first }.distinct())
        assertEquals(
            listOf(
                KeyboardLayouts.ACTION_SWIPE_RIGHT,
                KeyboardLayouts.ACTION_SWIPE_UP,
                KeyboardLayouts.ACTION_SWIPE_DOWN,
                KeyboardLayouts.ACTION_SWIPE_LEFT
            ),
            moves.distinct()
        )
        assertEquals(true, "q" in words())
    }

    @Test
    fun holdingTheSpaceBarAlsoEmptiesTheKeys() {
        for (talks in listOf(false, true)) {
            keyboard.talksOnSpace = talks
            val space = press(KeyAction.Space)
            hold(1500)
            assertEquals(emptyList<String>(), words())
            lift(space)
            hold(400)
        }
    }

    @Test
    fun liftingAfterTheKeysWentBlankTypesNothing() {
        val still = press(KeyAction.Space)
        hold(1500)
        lift(still)
        assertEquals(listOf(KeyAction.Space to KeyboardLayouts.ACTION_LONG_PRESS), typed)

        typed.clear()
        cursorMoves = false
        val up = press(KeyAction.Space)
        move(up, 0f, -60f)
        lift(up)
        assertEquals(emptyList<Int>(), typed.map { it.second }.filter { it == KeyboardLayouts.ACTION_TAP })
    }

    @Test
    fun aLostLiftDoesNotLeaveTheKeyboardBlank() {
        val space = press(KeyAction.Space)
        move(space, 60f, 0f)
        hold(400)
        down.clear()
        typed.clear()
        val next = press(letter('a'))
        lift(next)
        hold(400)
        assertEquals(tapped(letter('a')), typed)
        assertEquals(true, "q" in words())
    }

    @Test
    fun hidingTheKeyboardMidSlideBringsTheLabelsBack() {
        val space = press(KeyAction.Space)
        move(space, 60f, 0f)
        hold(400)
        assertEquals(emptyList<String>(), words())
        keyboard.setLayout(KeyboardLayout.QWERTY)
        hold(400)
        assertEquals(true, "q" in words())
    }

    @Test
    fun aPanelWhoseSpaceMovesNoCursorNeverGoesBlank() {
        movesCursor = false
        val space = press(KeyAction.Space)
        move(space, 60f, 0f)
        hold(1500)
        assertEquals(true, "q" in words())
        lift(space)

        typed.clear()
        val slid = press(KeyAction.Space)
        move(slid, 60f, 0f)
        lift(slid)
        assertEquals(emptyList<Pair<KeyAction, Int>>(), typed)
    }

    @Test
    fun aHoldTheKeyboardDidNotTakeKeepsTheLabels() {
        holdsSpace = false
        val space = press(KeyAction.Space)
        hold(1500)
        assertEquals(true, "q" in words())
        lift(space)
    }

    @Test
    fun withTheSettingOffTheKeysKeepTheirLabels() {
        RuntimeEnvironment.getApplication().getSharedPreferences("msime_settings", 0).edit()
            .putBoolean("space_swipe_cursor", false).commit()
        keyboard.refreshColors()
        val space = press(KeyAction.Space)
        move(space, 60f, 0f)
        hold(400)
        assertEquals(true, "q" in words())
        lift(space)
    }
}
