/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.os.Handler
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withClip
import kotlin.math.abs
import kotlin.math.roundToInt

private const val NOTCH_DP = 13f
private const val OPEN_DP = 12f
private const val EDGE_TICK_MS = 60L
private const val EDGE_STEP_DP = 5f
private const val EDGE_GAIN = 1f / 30
private const val EDGE_FASTEST_DP = 2 * NOTCH_DP
private const val MARKS_PER_GROUP = 4
private const val MARK_DP = 1f
private const val SHORT_MARK_DP = 5f
private const val LONG_MARK_DP = 13f
private const val SHORT_MARK_ALPHA = 0x52
private const val LONG_MARK_ALPHA = 0x80
private const val ERASED_ALPHA = 0x57
private const val ICON_HALF_DP = 11f
private const val MOVE_MS = 200f

class EraseRuler(private val density: Float, private val timer: Handler, private val host: Host) {
    interface Host {
        fun eraseTo(count: Int): Boolean

        fun eraseMoved()
    }

    class Colours(val track: Int, val mark: Int, val accent: Int, val onAccent: Int)

    private val row = RectF()
    private val key = RectF()
    private val shape = RectF()
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)
    private var stops = EraseStops(1)
    private var anchor = 0f
    private var slid = 0f
    private var beyond = 0f
    private var running = false
    private var changedAt = 0L
    private var leaving = false
    private var refused = false
    private var farthest = 0

    var open = false
        private set
    var count = 0
        private set
    val visible get() = open || leaving

    val untouched get() = farthest == 0

    var reached = 0f
        private set

    private val travel get() = row.width() - key.width()

    private val edge = object : Runnable {
        override fun run() {
            beyond += minOf(EDGE_FASTEST_DP, EDGE_STEP_DP + beyond / density * EDGE_GAIN) * density
            settle()
            if (!refused) timer.postDelayed(this, EDGE_TICK_MS)
        }
    }

    fun wants(across: Float, along: Float): Boolean = across <= -OPEN_DP * density && -across >= abs(along)

    fun open(row: RectF, key: RectF, stops: EraseStops, x: Float, now: Long) {
        this.row.set(row)
        this.key.set(key)
        this.stops = stops
        anchor = x
        slid = 0f
        reached = 0f
        beyond = 0f
        count = 0
        farthest = 0
        refused = false
        open = true
        leaving = false
        changedAt = now
    }

    fun moveTo(x: Float) {
        slid = (anchor - x).coerceIn(0f, travel)
        reached = maxOf(reached, slid)
        settle()
        val atEdge = slid >= travel - density
        if (atEdge == running) return
        running = atEdge
        timer.removeCallbacks(edge)
        if (atEdge && !refused) timer.postDelayed(edge, EDGE_TICK_MS)
    }

    fun close(now: Long) {
        timer.removeCallbacks(edge)
        running = false
        if (!open) return
        open = false
        leaving = true
        changedAt = now
    }

    private fun settle() {
        val notch = NOTCH_DP * density
        beyond = beyond.coerceAtMost(maxOf(0f, stops.farthest * notch + notch - travel))
        val reach = slid * (travel + beyond) / travel
        val wanted = stops.passed(reach / notch)
        if (refused || wanted == count) return
        refused = !host.eraseTo(wanted)
        if (refused) return
        count = wanted
        farthest = maxOf(farthest, count)
        host.eraseMoved()
    }

    fun moving(now: Long, animated: Boolean): Boolean {
        val going = animated && now - changedAt < MOVE_MS
        if (!going) leaving = false
        return going
    }

    fun draw(canvas: Canvas, paint: Paint, radius: Float, colours: Colours, icon: Drawable?, now: Long) {
        if (!visible) return
        val moved = ease.getInterpolation(((now - changedAt) / MOVE_MS).coerceIn(0f, 1f))
        val shown = if (open) moved else 1 - moved
        val knob = key.left - if (open) slid else slid * shown
        shape.set(row.left + travel * (1 - shown), row.top, row.right, row.bottom)
        canvas.withClip(shape) {
            paint.color = colours.track
            drawRoundRect(row, radius, radius, paint)
            shape.set(knob, row.top, row.right, row.bottom)
            paint.color = ColorUtils.setAlphaComponent(colours.accent, ERASED_ALPHA)
            drawRoundRect(shape, radius, radius, paint)
            drawMarks(this, paint, colours)
            drawKnob(this, paint, radius, colours, icon, knob)
        }
    }

    private fun drawKnob(canvas: Canvas, paint: Paint, radius: Float, colours: Colours, icon: Drawable?, left: Float) {
        shape.set(left, row.top, left + key.width(), row.bottom)
        paint.color = colours.accent
        canvas.drawRoundRect(shape, radius, radius, paint)
        val half = ICON_HALF_DP * density
        icon?.setTint(colours.onAccent)
        icon?.setBounds(
            (shape.centerX() - half).roundToInt(),
            (shape.centerY() - half).roundToInt(),
            (shape.centerX() + half).roundToInt(),
            (shape.centerY() + half).roundToInt()
        )
        icon?.draw(canvas)
    }

    private fun drawMarks(canvas: Canvas, paint: Paint, colours: Colours) {
        val notch = NOTCH_DP * density
        val wide = MARK_DP * density / 2
        var index = 1
        while (row.right - index * notch > row.left + notch / 2) {
            val long = index % MARKS_PER_GROUP == 2
            val x = row.right - index * notch
            val tall = (if (long) LONG_MARK_DP else SHORT_MARK_DP) * density / 2
            paint.color = ColorUtils.setAlphaComponent(colours.mark, if (long) LONG_MARK_ALPHA else SHORT_MARK_ALPHA)
            canvas.drawRect(x - wide, row.centerY() - tall, x + wide, row.centerY() + tall, paint)
            index++
        }
    }
}
