/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import kotlin.math.abs

private const val SIDEWAYS_START_DP = SWIPE_SLOP_DP
private const val VERTICAL_START_DP = 24f
private const val LINE_DP = 26f
private const val VERTICAL_BIAS = 1.3f
private const val SLOW_DP_PER_MILLI = 0.35f
private const val FAST_DP_PER_MILLI = 1.6f
private const val FASTEST_GAIN = 1.2f
private const val MOST_STEPS_AT_ONCE = 12
private const val ALONE_AFTER_MILLIS = 300L
private const val HIDE_MILLIS = 120f
private const val SHOW_MILLIS = 200f

class CursorStride(val dp: Float, val hastens: Boolean = true)

internal class CursorPad(private val host: Host) {
    interface Host {
        fun step(direction: Int): Boolean

        fun stride(): CursorStride
    }

    private class Point(val x: Float, val y: Float)

    var open = false
        private set
    private var openedAt = 0L
    private var held = false
    private var steps = 0
    private var closedAt = Long.MIN_VALUE
    private var inkAtTurn = 1f
    private var at = Point(0f, 0f)
    private var movedAt = 0L
    private var across = 0f
    private var down = 0f

    fun start(fromX: Float, fromY: Float, x: Float, y: Float, now: Long): Boolean {
        val dx = x - fromX
        val dy = y - fromY
        when {
            abs(dx) > SIDEWAYS_START_DP && abs(dx) > abs(dy) -> open(fromX + towards(dx, SIDEWAYS_START_DP), y, now)
            abs(dy) > VERTICAL_START_DP && abs(dy) > abs(dx) -> open(x, fromY + towards(dy, VERTICAL_START_DP), now)
            else -> return false
        }
        return true
    }

    fun open(x: Float, y: Float, now: Long, held: Boolean = false) {
        if (open) return
        this.held = held
        inkAtTurn = ink(now, animated = true)
        open = true
        openedAt = now
        steps = 0
        at = Point(x, y)
        movedAt = now
        across = 0f
        down = 0f
    }

    fun move(x: Float, y: Float, now: Long) {
        if (!open) return
        val dx = x - at.x
        val dy = y - at.y
        val gain = gain(maxOf(abs(dx), abs(dy)), now - movedAt)
        at = Point(x, y)
        movedAt = now
        val taken = steps
        if (abs(dy) > abs(dx) * VERTICAL_BIAS) {
            down = walk(down + dy, KeyboardLayouts.ACTION_SWIPE_UP, KeyboardLayouts.ACTION_SWIPE_DOWN) { LINE_DP }
            if (steps != taken) across = 0f
        } else {
            across = walk(
                across + if (host.stride().hastens) dx * gain else dx,
                KeyboardLayouts.ACTION_SWIPE_LEFT,
                KeyboardLayouts.ACTION_SWIPE_RIGHT
            ) { host.stride().dp }
            if (steps != taken) down = 0f
        }
    }

    fun close(now: Long) {
        if (!open) return
        inkAtTurn = ink(now, animated = true)
        open = false
        closedAt = now
    }

    fun brushed(now: Long): Boolean = open && !held && steps == 0 && now - openedAt < ALONE_AFTER_MILLIS

    fun hasTheKeyboard(now: Long): Boolean = open && steps > 0 && now - openedAt >= ALONE_AFTER_MILLIS

    fun ink(now: Long, animated: Boolean): Float {
        if (!animated) return if (open) 0f else 1f
        if (open) return (inkAtTurn - (now - openedAt) / HIDE_MILLIS).coerceIn(0f, 1f)
        if (closedAt == Long.MIN_VALUE) return 1f
        return (inkAtTurn + (now - closedAt) / SHOW_MILLIS).coerceIn(0f, 1f)
    }

    private fun walk(travelled: Float, back: Int, forth: Int, stride: () -> Float): Float {
        var left = travelled
        repeat(MOST_STEPS_AT_ONCE) {
            val step = stride()
            if (abs(left) < step) return left
            val direction = if (left < 0) back else forth
            left -= towards(left, step)
            steps++
            if (!host.step(direction)) return 0f
        }
        return 0f
    }

    private fun gain(distance: Float, elapsed: Long): Float {
        if (elapsed <= 0) return 1f
        val speed = distance / elapsed
        val haste = (speed - SLOW_DP_PER_MILLI) / (FAST_DP_PER_MILLI - SLOW_DP_PER_MILLI)
        return 1f + FASTEST_GAIN * haste.coerceIn(0f, 1f)
    }

    private fun towards(delta: Float, length: Float) = if (delta < 0) -length else length
}
