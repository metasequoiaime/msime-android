/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolSlideTest {
    private val key = KeyboardLayouts.Key("q", KeyAction.Letter('q'))

    private fun flick(frame: Long): List<Float> {
        val slide = SymbolSlide()
        slide.follow(key, 1f, 0)
        slide.letGo(key, typed = false, now = 0)
        slide.letGo(key, typed = true, now = 0)
        return (1..600 / frame).map {
            slide.advance(it * frame, animated = true)
            slide.progress(key)
        }
    }

    @Test
    fun theFingerThatCountsAsASwipeIsTheOneThatFinishesTheSlide() {
        for (action in listOf(key.action, KeyAction.Shift)) {
            val reach = symbolReach(action)
            for (across in 0..40) {
                for (along in 0..60) {
                    val swipes = swipeIntent(action, across.toFloat(), along.toFloat(), reach) != null
                    val progress = slideProgress(across.toFloat(), along.toFloat(), reach)
                    assertEquals("$action $across $along", swipes, progress == 1f)
                }
            }
        }
    }

    @Test
    fun aFlickMovesWithoutAJumpReachesTheSymbolAndEndsOnTheLetter() {
        val shown = listOf(0f) + flick(8)
        assertTrue(shown.zipWithNext().all { (from, to) -> abs(to - from) < 0.2f })
        assertTrue(shown.max() in 0.98f..1f)
        assertTrue("${shown[9]}", shown[9] > 0.9f)
        assertEquals(0f, shown.last())
    }

    private fun firstFrameAfterResting(move: SymbolSlide.(Long) -> Unit): Float {
        val slide = SymbolSlide()
        slide.follow(key, 1f, 0)
        for (now in 0L..400L step 8) slide.advance(now, animated = true)
        assertEquals(1f, slide.progress(key))
        slide.move(1000)
        slide.advance(1008, animated = true)
        return slide.progress(key)
    }

    @Test
    fun aFingerThatRestedMovesOnWithoutAJump() {
        val back = firstFrameAfterResting { follow(key, 0.5f, it) }
        val gone = firstFrameAfterResting { letGo(key, typed = false, now = it) }
        assertTrue("$back", back in 0.9f..0.999f)
        assertTrue("$gone", gone in 0.9f..0.999f)
    }

    @Test
    fun theSlideLooksTheSameAtSixtyAndAHundredAndTwentyFrames() {
        val fast = flick(8).filterIndexed { index, _ -> index % 2 == 1 }
        val slow = flick(16)
        slow.zip(fast).take(4).forEach { (one, other) -> assertEquals(other, one, 0.01f) }
    }

    @Test
    fun withoutAnimationsItSwitchesAtOnce() {
        val slide = SymbolSlide()
        slide.follow(key, 1f, 0)
        slide.advance(0, animated = false)
        assertEquals(1f, slide.progress(key))

        slide.letGo(key, typed = true, now = 0)
        slide.advance(8, animated = false)
        slide.advance(16, animated = false)
        assertEquals(0f, slide.progress(key))
    }
}
