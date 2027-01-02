/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.exp

internal const val SLIDE_FACE_START_DP = 10f
private const val FOLLOWING = 60f
private const val RETURNING = 30f
private const val ARRIVED = 0.98f
private const val GONE = 0.004f
private const val STILL = 0.05f
private const val LINGER_MILLIS = 70L
private const val LONGEST_FRAME_MILLIS = 64L
private const val MILLIS = 1000f
private const val LETTER_DRIFT = 0.34f
private const val LETTER_SHRINK = 0.4f
private const val LETTER_FADE = 1.4f

internal fun slideProgress(acrossDp: Float, alongDp: Float, reach: SymbolReach = LETTER_REACH): Float {
    val reached = (alongDp - SLIDE_FACE_START_DP) / (reach.travelDp - SLIDE_FACE_START_DP)
    val steep = if (acrossDp == 0f) 1f else alongDp / (abs(acrossDp) * reach.steepness)
    return minOf(reached, steep).coerceIn(0f, 1f)
}

internal class SymbolSlide {
    private class Flight(val key: KeyboardLayouts.Key, var seen: Long) {
        var shown = 0f
        var speed = 0f
        var target = 0f
        var stiffness = FOLLOWING
        var typed = false
        var leavesAt = Long.MAX_VALUE

        val resting: Boolean get() = shown == target && speed == 0f

        fun wake(now: Long) {
            if (resting) seen = now
        }

        fun advance(now: Long, animated: Boolean) {
            val elapsed = (now - seen).coerceIn(0L, LONGEST_FRAME_MILLIS) / MILLIS
            seen = now
            if (animated) spring(elapsed) else jump()
            if (!typed) return
            if (leavesAt == Long.MAX_VALUE && shown >= ARRIVED) leavesAt = now + LINGER_MILLIS
            if (!animated || now >= leavesAt) leave()
        }

        fun leave() {
            typed = false
            target = 0f
            stiffness = RETURNING
        }

        private fun jump() {
            shown = target
            speed = 0f
        }

        private fun spring(elapsed: Float) {
            val offset = shown - target
            val pull = speed + offset * stiffness
            val decay = exp(-stiffness * elapsed)
            shown = target + (offset + pull * elapsed) * decay
            speed = (speed - pull * stiffness * elapsed) * decay
            if (abs(shown - target) < GONE && abs(speed) < STILL) jump()
        }
    }

    private val flights = mutableListOf<Flight>()

    fun follow(key: KeyboardLayouts.Key, progress: Float, now: Long) {
        val flight = flights.firstOrNull { it.key === key }
            ?: Flight(key, now).takeIf { progress > 0f }?.also(flights::add)
            ?: return
        flight.wake(now)
        flight.target = progress
        flight.stiffness = FOLLOWING
        flight.typed = false
        flight.leavesAt = Long.MAX_VALUE
    }

    fun letGo(key: KeyboardLayouts.Key, typed: Boolean, now: Long) {
        val flight = flights.firstOrNull { it.key === key } ?: return
        flight.wake(now)
        if (!typed) return flight.leave()
        flight.target = 1f
        flight.stiffness = FOLLOWING
        flight.typed = true
    }

    fun advance(now: Long, animated: Boolean): Boolean {
        flights.forEach { it.advance(now, animated) }
        flights.removeAll { it.resting && it.target == 0f && !it.typed }
        return flights.any { it.typed || !it.resting }
    }

    fun progress(key: KeyboardLayouts.Key): Float = flights.firstOrNull { it.key === key }?.shown ?: 0f

    fun clear() = flights.clear()
}

internal class SlideGlyph(val text: String, val paint: Paint, val centre: PointF)

internal class SlideFace {
    private val bounds = Rect()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { isLinearText = true }

    fun centreOf(text: String, x: Float, baseline: Float, ink: Paint): PointF {
        ink.getTextBounds(text, 0, text.length, bounds)
        return PointF(x - ink.measureText(text) / 2f + bounds.exactCenterX(), baseline + bounds.exactCenterY())
    }

    fun drawLetter(canvas: Canvas, letter: SlideGlyph, face: RectF, progress: Float, direction: Int) {
        val seen = 1f - progress * LETTER_FADE
        if (seen <= 0f) return
        val drift = direction * progress * LETTER_DRIFT * face.height()
        draw(canvas, letter, PointF(letter.centre.x, letter.centre.y + drift), 1f - LETTER_SHRINK * progress, seen)
    }

    fun drawLeaving(canvas: Canvas, face: RectF, progress: Float, direction: Int, draw: () -> Unit) {
        val seen = 1f - progress * LETTER_FADE
        if (seen <= 0f) return
        val scale = 1f - LETTER_SHRINK * progress
        val saved = canvas.saveLayerAlpha(face, (OPAQUE * seen.coerceAtMost(1f)).toInt())
        canvas.translate(0f, direction * progress * LETTER_DRIFT * face.height())
        canvas.scale(scale, scale, face.centerX(), face.centerY())
        draw()
        canvas.restoreToCount(saved)
    }

    fun drawSymbol(canvas: Canvas, symbol: SlideGlyph, face: RectF, progress: Float, full: Paint, printed: Boolean) {
        val from = symbol.centre
        val centre = PointF(
            from.x + (face.centerX() - from.x) * progress,
            from.y + (face.centerY() - from.y) * progress
        )
        val smallest = symbol.paint.textSize / full.textSize
        val colour = ColorUtils.blendARGB(symbol.paint.color, full.color, progress.coerceIn(0f, 1f))
        paint.set(full)
        paint.color = colour
        draw(
            canvas,
            SlideGlyph(symbol.text, paint, from),
            centre,
            smallest + (1f - smallest) * progress,
            if (printed) 1f else progress
        )
    }

    private fun draw(canvas: Canvas, glyph: SlideGlyph, centre: PointF, scale: Float, seen: Float) {
        val ink = glyph.paint
        val colour = ink.color
        ink.color = ColorUtils.setAlphaComponent(colour, (colour.ushr(ALPHA_SHIFT) * seen.coerceIn(0f, 1f)).toInt())
        ink.getTextBounds(glyph.text, 0, glyph.text.length, bounds)
        val saved = canvas.save()
        canvas.translate(centre.x, centre.y)
        canvas.scale(scale, scale)
        val x = ink.measureText(glyph.text) / 2f - bounds.exactCenterX()
        canvas.drawText(glyph.text, x, -bounds.exactCenterY(), ink)
        canvas.restoreToCount(saved)
        ink.color = colour
    }

    private companion object {
        const val ALPHA_SHIFT = 24
        const val OPAQUE = 255
    }
}
