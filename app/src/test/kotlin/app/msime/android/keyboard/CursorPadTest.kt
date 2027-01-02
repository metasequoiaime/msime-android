/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val LEFT = KeyboardLayouts.ACTION_SWIPE_LEFT
private const val RIGHT = KeyboardLayouts.ACTION_SWIPE_RIGHT
private const val UP = KeyboardLayouts.ACTION_SWIPE_UP
private const val DOWN = KeyboardLayouts.ACTION_SWIPE_DOWN

class CursorPadTest {
    private val steps = mutableListOf<Int>()
    private var room = Int.MAX_VALUE
    private var hastens = true
    private val pad = CursorPad(object : CursorPad.Host {
        override fun stride() = CursorStride(10f, hastens)

        override fun step(direction: Int): Boolean {
            steps += direction
            return room-- > 0
        }
    })

    private fun opened() = pad.also { it.open(0f, 0f, 0L) }

    @Test
    fun aShortSlideOpensNothing() {
        assertFalse(pad.start(0f, 0f, 15f, 0f, 0L))
        assertFalse(pad.start(0f, 0f, 5f, 23f, 0L))
        assertFalse(pad.open)
    }

    @Test
    fun aSlideEitherWayOpensIt() {
        assertTrue(pad.start(0f, 0f, 17f, 3f, 0L))
        pad.close(0L)
        assertTrue(pad.start(0f, 0f, 3f, -25f, 0L))
    }

    @Test
    fun aSlowFingerMovesTheCursorByItsOwnDistance() {
        val pad = opened()
        (1..40).forEach { pad.move(it.toFloat(), 0f, it * 10L) }
        assertEquals(List(4) { RIGHT }, steps)
        (39 downTo 0).forEach { pad.move(it.toFloat(), 0f, 400L + (40 - it) * 10L) }
        assertEquals(List(4) { RIGHT } + List(4) { LEFT }, steps)
    }

    @Test
    fun aQuickFingerGoesFurther() {
        val pad = opened()
        (1..10).forEach { pad.move(it * 16f, 0f, it * 10L) }
        assertTrue("$steps", steps.size > 30)
    }

    @Test
    fun pagesTurnByDistanceAloneHoweverQuickTheFinger() {
        hastens = false
        val pad = opened()
        (1..10).forEach { pad.move(it * 16f, 0f, it * 10L) }
        assertEquals(16, steps.size)
    }

    @Test
    fun aSidewaysSlideThatBendsNeverChangesLines() {
        val pad = opened()
        var y = 0f
        var x = 0f
        (1..30).forEach {
            x += 12f
            pad.move(x, y, it * 40L - 20L)
            y += 3f
            pad.move(x, y, it * 40L)
        }
        assertEquals(listOf(RIGHT), steps.distinct())
    }

    @Test
    fun goingUpAndDownChangesLinesWithoutDriftingSideways() {
        val pad = opened()
        (1..9).forEach { pad.move(it * 2f, it * -6f, it * 20L) }
        assertEquals(listOf(UP, UP), steps)
        steps.clear()
        (1..9).forEach { pad.move(18f, -54f + it * 6f, 200L + it * 20L) }
        assertEquals(listOf(DOWN, DOWN), steps)
    }

    @Test
    fun turningBackAtAnEndAnswersAtOnce() {
        val pad = opened()
        room = 0
        (1..100).forEach { pad.move(it.toFloat(), 0f, it * 10L) }
        steps.clear()
        room = 9
        (1..11).forEach { pad.move(100f - it, 0f, 1000L + it * 10L) }
        assertEquals(listOf(LEFT), steps)
    }

    @Test
    fun labelsFadeOutWhileItIsOpenAndComeBack() {
        val pad = opened()
        assertEquals(0.5f, pad.ink(60L, animated = true), 0.01f)
        assertEquals(0f, pad.ink(120L, animated = true), 0f)
        assertEquals(0f, pad.ink(0L, animated = false), 0f)
        pad.close(500L)
        assertEquals(0.5f, pad.ink(600L, animated = true), 0.01f)
        assertEquals(1f, pad.ink(700L, animated = true), 0f)
        assertEquals(1f, pad.ink(500L, animated = false), 0f)
    }

    @Test
    fun otherFingersCountUntilTheCursorHasMovedForAWhile() {
        val pad = opened()
        assertFalse(pad.hasTheKeyboard(900L))
        pad.move(20f, 0f, 200L)
        assertFalse(pad.hasTheKeyboard(299L))
        assertTrue(pad.hasTheKeyboard(300L))
    }
}
