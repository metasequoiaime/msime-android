/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import app.msime.android.theme.Ui

private const val FALLBACK_PRIMARY = 0xFF2E6B4F.toInt()
private const val FALLBACK_EMPTY = 0xFFDDE5DB.toInt()

private fun primary(context: Context) =
    Ui.attrColor(context, com.google.android.material.R.attr.colorPrimary, FALLBACK_PRIMARY)

private fun empty(context: Context) =
    Ui.attrColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, FALLBACK_EMPTY)

@SuppressLint("ViewConstructor")
class HeatCalendarView(context: Context, private val cells: List<HeatCell>, private val onPick: (HeatCell) -> Unit) :
    View(context) {
    private val step = Ui.dp(context, 16f)
    private val gap = Ui.dp(context, 2f)
    private val leading = cells.firstOrNull()?.date?.dayOfWeek?.value?.minus(1) ?: 0
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var touched: HeatCell? = null

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension((leading + cells.size + 6) / 7 * step, 7 * step)
    }

    override fun onDraw(canvas: Canvas) {
        cells.forEachIndexed { index, cell ->
            val slot = leading + index
            val left = (slot / 7 * step).toFloat()
            val top = (slot % 7 * step).toFloat()
            paint.color = if (cell.level == 0) empty(context) else primary(context)
            if (cell.level > 0) paint.alpha = 255 * cell.level / 4
            canvas.drawRect(left, top, left + step - gap, top + step - gap, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val slot = event.x.toInt() / step * 7 + event.y.toInt() / step
        touched = cells.getOrNull(slot - leading)
        if (event.action == MotionEvent.ACTION_UP) performClick()
        return true
    }

    override fun performClick(): Boolean {
        touched?.let(onPick)
        return super.performClick()
    }
}

@SuppressLint("ViewConstructor")
class HourBarsView(context: Context, private val chars: List<Long>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Ui.dp(context, 14f)

    init {
        contentDescription = chars.withIndex()
            .filter { it.value > 0 }
            .joinToString("，") { "${it.index} 时 ${it.value} 字" }
    }

    override fun onDraw(canvas: Canvas) {
        val slot = width.toFloat() / chars.size
        val floor = (height - label).toFloat()
        val max = chars.maxOrNull()?.takeIf { it > 0 } ?: 1
        chars.forEachIndexed { hour, value ->
            paint.color = if (value == 0L) empty(context) else primary(context)
            val top = floor - maxOf(Ui.dp(context, 2f).toFloat(), floor * value / max)
            canvas.drawRect(hour * slot + slot * 0.15f, top, (hour + 1) * slot - slot * 0.15f, floor, paint)
        }
        paint.color = primary(context)
        paint.textSize = label * 0.8f
        for (hour in listOf(0, 6, 12, 18)) canvas.drawText("$hour", hour * slot, height.toFloat(), paint)
    }
}
