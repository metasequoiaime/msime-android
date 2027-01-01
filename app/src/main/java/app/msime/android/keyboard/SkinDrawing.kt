/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import app.msime.android.skin.SkinDesign
import app.msime.android.skin.paint.KeyArt
import app.msime.android.skin.paint.KeyOutline

private const val HALO_STROKE_DP = 2f
private const val HALO_RADIUS_DP = 8f

internal class SkinDrawing(val design: SkinDesign, private val density: Float) {
    private val art = KeyArt(design, density)
    private val motions = KeyMotions()
    private val face = RectF()
    private val cell = RectF()
    private val bounds = Rect()
    private var outline: KeyOutline? = null

    fun press(key: KeyboardLayouts.Key, now: Long, animated: Boolean) = motions.press(key, now, animated)

    fun release(key: KeyboardLayouts.Key, now: Long) = motions.release(key, now)

    fun forgetMotions() = motions.clear()

    fun moving(now: Long) = motions.moving(now, design.pressAnimation)

    fun pose(canvas: Canvas, key: KeyboardLayouts.Key, rect: RectF, now: Long) {
        val pose = motions.pose(key, now, design.pressAnimation)
        canvas.translate(0f, pose.dropDp * density)
        canvas.scale(pose.scale, pose.scale, rect.centerX(), rect.centerY())
    }

    fun key(
        canvas: Canvas,
        key: KeyboardLayouts.Key,
        rect: RectF,
        shiftLit: Boolean,
        besideMarks: Boolean,
        held: Boolean = false
    ): SkinKey {
        val worn = skinKey(design, key, shiftLit, besideMarks)
        val skinned = if (held) worn.copy(face = worn.face.held()) else worn
        cell.set(rect)
        art.draw(canvas, cell, skinned.face)
        art.face(cell, rect)
        outline = art.outline(rect.width(), rect.height())
        face.set(rect)
        return skinned
    }

    fun label(canvas: Canvas, label: String, x: Float, baseline: Float, ink: Paint) {
        val shape = outline ?: return
        ink.getTextBounds(label, 0, label.length, bounds)
        val room = shape.room(baseline + bounds.top - face.top, baseline + bounds.bottom - face.top, art.inkMargin)
        val width = ink.measureText(label)
        if (room > 0f && width > room) ink.textScaleX = room / width
        canvas.drawText(label, x, baseline, ink)
        ink.textScaleX = 1f
    }

    fun corner(canvas: Canvas, symbol: String, x: Float, baseline: Float, ink: Paint) {
        val inward = cornerInset(symbol, x, baseline, ink) ?: return
        canvas.drawText(symbol, x - inward, baseline + inward, ink)
    }

    fun cornerInset(symbol: String, x: Float, baseline: Float, ink: Paint): Float? {
        val shape = outline ?: return null
        ink.getTextBounds(symbol, 0, symbol.length, bounds)
        val start = x - ink.measureText(symbol) / 2f - face.left
        val limit = minOf(face.width(), face.height()) / 2f
        var moved = 0f
        while (moved <= limit) {
            val left = start - moved + bounds.left
            val right = start - moved + bounds.right
            val down = baseline + moved - face.top
            if (shape.fits(left, down + bounds.top, right, down + bounds.bottom, art.inkMargin)) return moved
            moved += density
        }
        return null
    }

    fun clip(canvas: Canvas) {
        val shape = outline ?: return
        canvas.clipPath(shape.path().apply { offset(face.left, face.top) })
    }

    fun halos(canvas: Canvas, now: Long, ink: Paint, accent: Int, keyRect: (KeyboardLayouts.Key) -> RectF?) {
        for ((key, halo) in motions.halos(now, design.pressAnimation)) {
            val rect = keyRect(key) ?: continue
            art.face(rect, rect)
            val spread = halo.spreadDp * density
            rect.inset(-spread, -spread)
            ink.style = if (halo.filled) Paint.Style.FILL else Paint.Style.STROKE
            ink.strokeWidth = HALO_STROKE_DP * density
            ink.color = ColorUtils.setAlphaComponent(accent, Math.round(halo.alpha * 255))
            val radius = HALO_RADIUS_DP * density + spread
            canvas.drawRoundRect(rect, radius, radius, ink)
        }
    }
}
