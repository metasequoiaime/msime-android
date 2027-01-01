/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val ICON_DP = 24f
private const val BADGE_CENTER_DP = 13f
private const val BADGE_RADIUS_DP = 7f
private const val BADGE_HIT_DP = 12f
private const val LIFTED_SCALE = 1.25f

@SuppressLint("ViewConstructor")
internal class ToolbarPreviewRow(
    context: Context,
    attrs: AttributeSet?,
    private val onReorder: (ToolbarTool, Int) -> Unit,
    private val onRemove: (ToolbarTool) -> Unit
) : ViewGroup(context, attrs) {

    private class Press(val slot: Int, val x: Float, val y: Float, val onBadge: Boolean) {
        var moved = false
        var dragging = false
        var target = slot
    }

    private var tools: List<ToolbarTool> = emptyList()
    private var press: Press? = null
    private var states = ToolStates()
    private var accent = 0
    private var onAccent = 0
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        setWillNotDraw(false)
    }

    private var layout = ToolbarLayout.FIXED
    private var removable: (ToolbarTool) -> Boolean = { true }

    private val first: Int get() = if (layout == ToolbarLayout.FIXED) 1 else 0

    fun show(
        shown: List<ToolbarTool>,
        current: ToolStates,
        arrangement: ToolbarLayout = layout,
        canRemove: (ToolbarTool) -> Boolean = removable
    ) {
        layout = arrangement
        removable = canRemove
        press = null
        tools = shown
        states = current
        removeAllViews()
        val palette = ThemeManager.keyboardPalette(context)
        accent = palette.accentKeyBackground
        onAccent = palette.accentKeyText
        if (layout == ToolbarLayout.FIXED) {
            val face = ToolDrawable(context, ToolbarTool.EMOJI.face(states).icon)
            addView(cell(face, context.getString(R.string.tool_emoji), palette.candidateText))
        }
        shown.forEach { tool ->
            val name = context.getString(tool.title)
            val icon = tool.picture(context, states)
            val view = cell(icon, context.getString(R.string.toolbar_item_on_bar, name), palette.candidateText)
            view.accessibilityDelegate = actions(tool)
            addView(view)
        }
    }

    private fun cell(icon: Drawable, description: String, tint: Int): ImageView {
        val view = ImageView(context)
        view.setImageDrawable(icon)
        view.setColorFilter(tint)
        view.scaleType = ImageView.ScaleType.CENTER
        view.contentDescription = description
        view.isFocusable = true
        return view
    }

    private fun actions(tool: ToolbarTool) = object : AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            listOfNotNull(
                R.id.toolbar_move_left to R.string.toolbar_move_left,
                R.id.toolbar_move_right to R.string.toolbar_move_right,
                (R.id.toolbar_remove to R.string.toolbar_remove).takeIf { removable(tool) }
            ).forEach { (id, label) ->
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, context.getString(label)))
            }
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
            when (action) {
                R.id.toolbar_move_left -> onReorder(tool, tools.indexOf(tool) - 1)
                R.id.toolbar_move_right -> onReorder(tool, tools.indexOf(tool) + 1)
                R.id.toolbar_remove -> onRemove(tool)
                else -> return super.performAccessibilityAction(host, action, args)
            }
            return true
        }
    }

    private fun geometry(span: Int = width) = ToolbarGeometry(
        span.toFloat(),
        childCount,
        resources.displayMetrics.density,
        spread = layout == ToolbarLayout.FREE
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.makeMeasureSpec(Ui.dp(context, ICON_DP), MeasureSpec.EXACTLY)
        for (slot in 0 until childCount) getChildAt(slot).measure(size, size)
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.getSize(heightMeasureSpec))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cells = geometry(r - l)
        for (slot in 0 until childCount) {
            val child = getChildAt(slot)
            val left = (cells.center(slot) - child.measuredWidth / 2f).roundToInt()
            val top = (b - t - child.measuredHeight) / 2
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> press = pressAt(event.x, event.y)

            MotionEvent.ACTION_MOVE -> press?.let { move(it, event.x, event.y) }

            MotionEvent.ACTION_UP -> {
                val released = press ?: return true
                press = null
                release(released, event.x, event.y)
            }

            MotionEvent.ACTION_CANCEL -> cancelDrag()
        }
        return true
    }

    private fun pressAt(x: Float, y: Float): Press? {
        val cells = geometry()
        val slot = (first until childCount).firstOrNull { x >= cells.left(it) && x < cells.right(it) } ?: return null
        return Press(slot, x, y, onBadge(slot, x, y))
    }

    private fun onBadge(slot: Int, x: Float, y: Float): Boolean {
        val reach = Ui.dp(context, BADGE_HIT_DP)
        return abs(x - badgeX(slot)) <= reach && abs(y - badgeY()) <= reach
    }

    private fun badgeX(slot: Int): Float = geometry().center(slot) + Ui.dp(context, BADGE_CENTER_DP)

    private fun badgeY(): Float = height / 2f - Ui.dp(context, BADGE_CENTER_DP)

    private fun move(current: Press, x: Float, y: Float) {
        if (!current.moved && hypot(x - current.x, y - current.y) <= touchSlop) return
        current.moved = true
        if (!current.dragging) {
            current.dragging = true
            if (abs(x - current.x) >= abs(y - current.y)) parent.requestDisallowInterceptTouchEvent(true)
            lift(current.slot)
        }
        val cells = geometry()
        val child = getChildAt(current.slot)
        child.translationX = x.coerceIn(cells.center(first), cells.center(childCount - 1)) - cells.center(current.slot)
        val target = cells.dropSlot(x)
        if (target != current.target) {
            current.target = target
            makeRoom(current.slot, target)
        }
        invalidate()
    }

    private fun lift(slot: Int) {
        val child = getChildAt(slot)
        child.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accent)
        }
        child.scaleX = LIFTED_SCALE
        child.scaleY = LIFTED_SCALE
        child.translationZ = 1f
    }

    private fun makeRoom(from: Int, to: Int) {
        val cells = geometry()
        for (slot in first until childCount) {
            if (slot == from) continue
            val shifted = when {
                slot in (from + 1)..to -> slot - 1
                slot in to until from -> slot + 1
                else -> slot
            }
            getChildAt(slot).animate().translationX(cells.center(shifted) - cells.center(slot))
        }
    }

    private fun release(released: Press, x: Float, y: Float) {
        val tool = tools[released.slot - first]
        if (released.dragging) {
            val from = geometry().center(released.slot) + getChildAt(released.slot).translationX
            onReorder(tool, released.target - first)
            settle(tool, from)
        } else if (!released.moved && released.onBadge && removable(tool) && onBadge(released.slot, x, y)) {
            onRemove(tool)
        }
    }

    private fun settle(tool: ToolbarTool, from: Float) {
        val index = tools.indexOf(tool)
        if (index < 0) return
        val slot = index + first
        val child = getChildAt(slot)
        child.translationX = from - geometry().center(slot)
        child.animate().translationX(0f)
    }

    fun cancelDrag() {
        val dragged = press?.dragging == true
        press = null
        if (dragged) show(tools, states).also { requestLayout() }
    }

    override fun onDetachedFromWindow() {
        cancelDrag()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) cancelDrag()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        val radius = Ui.dp(context, BADGE_RADIUS_DP).toFloat()
        for (slot in first until childCount) {
            if (!removable(tools[slot - first])) continue
            if (press?.dragging == true && press?.slot == slot) continue
            val x = badgeX(slot) + getChildAt(slot).translationX
            badgePaint.color = accent
            canvas.drawCircle(x, badgeY(), radius, badgePaint)
            badgePaint.color = onAccent
            val stroke = radius / 6f
            canvas.drawRect(x - radius / 2f, badgeY() - stroke, x + radius / 2f, badgeY() + stroke, badgePaint)
        }
    }
}
