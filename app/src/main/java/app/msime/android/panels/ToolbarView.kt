/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import app.msime.android.R
import app.msime.android.keyboard.OneHanded
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import kotlin.math.roundToInt

private const val ACTIVE_BLOCK_DP = 36f
private const val ACTIVE_RADIUS_DP = 10f
private const val SEPARATOR_WIDTH_DP = 1f
private const val SEPARATOR_HEIGHT_DP = 22f

fun toolbarMicrophone(context: Context): ImageButton = ImageButton(context).apply {
    setImageResource(R.drawable.ic_mic)
    setBackgroundResource(android.R.drawable.list_selector_background)
    contentDescription = context.getString(R.string.voice_mic)
}

class ToolbarView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ViewGroup(context, attrs) {

    interface Listener {
        fun onMenu()
        fun onTool(tool: ToolbarTool)
        fun onEdit()
    }

    var listener: Listener? = null
    private var hide: ImageButton? = null
    private var flagged: ImageButton? = null
    private var menu: ImageButton? = null
    private var emoji: ImageButton? = null
    private var microphone: ImageButton? = null
    private var layout = ToolbarLayout.FIXED
    private var row = emptyList<ToolbarTool>()
    private val activePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val separatorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private var activeTint: Int? = null
    private var baseTint = 0
    private var stateful = emptyList<Pair<ToolbarTool, ImageButton>>()

    val tools: List<ToolbarTool> get() = if (layout == ToolbarLayout.FREE) row else stateful.map { it.first }

    init {
        setWillNotDraw(false)
    }

    fun show(tools: List<ToolbarTool>, tint: Int, states: ToolStates, layout: ToolbarLayout = ToolbarLayout.FIXED) {
        this.layout = layout
        row = tools
        val free = layout == ToolbarLayout.FREE
        val palette = ThemeManager.keyboardPalette(context)
        activePaint.color = ThemeManager.toolbarActiveColor(context)
        separatorPaint.color = palette.divider
        separatorPaint.strokeWidth = Ui.dp(context, SEPARATOR_WIDTH_DP).toFloat()
        val design = ThemeManager.keyboardSkin(context)
        activeTint = design?.let { ThemeManager.keyboardPalette(context).activeBackground }
        baseTint = tint
        emoji = if (free) {
            null
        } else {
            addButton(tint) { listener?.onTool(ToolbarTool.EMOJI) }.also {
                it.setImageDrawable(ToolDrawable(context, ToolbarTool.EMOJI.face(states).icon))
                it.contentDescription = context.getString(R.string.tool_emoji)
            }
        }
        stateful = tools.filterNot { if (free) it.anchor else it.fixed }.map { tool ->
            tool to addButton(tint) { listener?.onTool(tool) }
        }
        update(states)
        val over = addButton(tint) { listener?.onMenu() }
        over.setImageResource(if (free) R.drawable.ic_grid_4 else R.drawable.ic_material_more_horiz)
        over.contentDescription = context.getString(R.string.tool_menu)
        menu = over
        val away = addButton(tint) { listener?.onTool(ToolbarTool.HIDE) }
        away.setImageResource(R.drawable.ic_material_expand_more)
        away.contentDescription = context.getString(R.string.tool_hide)
        hide = away
        flagged?.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        microphone?.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        arrange()
    }

    private fun arrange() {
        removeAllViews()
        val buttons = if (layout == ToolbarLayout.FREE) freeRow() else fixedRow()
        buttons.forEach(::addView)
    }

    private fun fixedRow(): List<View> =
        listOfNotNull(emoji) + stateful.map { it.second } + listOfNotNull(flagged, menu, microphone, hide)

    private fun freeRow(): List<View> {
        val others = stateful.toMap()
        val buttons = row.mapNotNull {
            when (it) {
                ToolbarTool.MENU -> menu
                ToolbarTool.MIC -> microphone
                ToolbarTool.HIDE -> hide
                else -> others[it]
            }
        }.toMutableList<View>()
        flagged?.let { buttons.add(maxOf(0, buttons.size - 1), it) }
        return buttons
    }

    fun update(states: ToolStates) {
        stateful.forEach { (tool, button) -> wear(button, tool, states) }
        invalidate()
    }

    private fun wear(button: ImageButton, tool: ToolbarTool, states: ToolStates) {
        button.contentDescription = tool.spoken(context, states)
        button.isSelected = tool == ToolbarTool.ONE_HANDED && states.oneHanded != OneHanded.OFF
        button.setColorFilter(activeTint?.takeIf { button.isSelected } ?: baseTint, PorterDuff.Mode.SRC_IN)
        val icon = tool.face(states).icon
        val worn = button.drawable as? ToolDrawable
        if (worn?.icon == icon) return
        val next = ToolDrawable(context, icon)
        button.setImageDrawable(next)
        worn?.let(next::swapFrom)
    }

    fun flag(button: ImageButton?) {
        if (button === flagged) return
        flagged = button
        button?.scaleType = ImageView.ScaleType.CENTER
        button?.editsOnLongPress()
        arrange()
    }

    fun microphone(button: ImageButton?) {
        if (button === microphone) return
        microphone = button
        button?.scaleType = ImageView.ScaleType.CENTER
        button?.setColorFilter(baseTint, PorterDuff.Mode.SRC_IN)
        arrange()
    }

    private fun addButton(tint: Int, onClick: () -> Unit): ImageButton {
        val button = ImageButton(context)
        button.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        button.scaleType = ImageView.ScaleType.CENTER
        button.setBackgroundResource(android.R.drawable.list_selector_background)
        button.setOnClickListener { onClick() }
        button.editsOnLongPress()
        return button
    }

    private fun View.editsOnLongPress() {
        setOnLongClickListener {
            listener?.onEdit()
            true
        }
    }

    private fun trailingCount(): Int =
        if (layout == ToolbarLayout.FREE) 0 else listOfNotNull(flagged, menu, microphone, hide).size

    private fun geometry(width: Int) = ToolbarGeometry(
        width.toFloat(),
        childCount,
        resources.displayMetrics.density,
        trailing = trailingCount(),
        spread = layout == ToolbarLayout.FREE
    )

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val cells = geometry(width)
        for (slot in 0 until childCount) {
            val left = cells.left(slot).roundToInt()
            val cellWidth = cells.right(slot).roundToInt() - left
            val button = getChildAt(slot)
            val offCentre = (2 * (cells.center(slot) - left) - cellWidth).roundToInt()
            button.setPadding(maxOf(0, offCentre), 0, maxOf(0, -offCentre), 0)
            button.measure(
                MeasureSpec.makeMeasureSpec(cellWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY)
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cells = geometry(r - l)
        for (slot in 0 until childCount) {
            val left = cells.left(slot).roundToInt()
            getChildAt(slot).layout(left, 0, cells.right(slot).roundToInt(), b - t)
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val cells = geometry(width)
        val half = Ui.dp(context, ACTIVE_BLOCK_DP) / 2f
        val radius = Ui.dp(context, ACTIVE_RADIUS_DP).toFloat()
        for (slot in 0 until childCount) {
            if (!getChildAt(slot).isSelected) continue
            val x = cells.center(slot)
            val y = height / 2f
            canvas.drawRoundRect(x - half, y - half, x + half, y + half, radius, radius, activePaint)
        }
        val leading = childCount - trailingCount()
        if (leading > 0 && leading < childCount) {
            val x = cells.separator()
            val halfH = (Ui.dp(context, SEPARATOR_HEIGHT_DP) - separatorPaint.strokeWidth) / 2f
            val y = height / 2f
            canvas.drawLine(x, y - halfH, x, y + halfH, separatorPaint)
        }
        super.dispatchDraw(canvas)
    }
}
