/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import app.msime.android.theme.paintSurface

private const val ROW_DP = 52f
private const val ACTION_DP = 48f
private const val GRID_CELL_DP = 56f
private const val GRID_COLUMNS = 5
private const val DIMMED = 0.38f
private const val BLOCK_RADIUS_DP = 8f
private const val BLOCK_INSET_DP = 3f

class ToolbarEditorView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    LinearLayout(context, attrs) {

    interface Listener {
        fun onChanged(ids: List<String>)
        fun onFull()
        fun onDone()
    }

    var listener: Listener? = null
    private var order: ToolbarOrder? = null
    private var states = ToolStates()

    var rowHeight = Ui.dp(context, ROW_DP)
        set(value) {
            field = value
            preview.layoutParams = preview.layoutParams.apply { height = value }
        }

    private val preview = ToolbarPreviewRow(
        context,
        null,
        onReorder = { tool, index -> order?.let { commit(it.move(tool, index)) } },
        onRemove = { tool -> order?.let { current -> current.toggle(tool)?.let(::commit) } }
    )
    private val grid = GridLayout(context).apply { columnCount = GRID_COLUMNS }
    private val done = action(R.string.toolbar_done) { listener?.onDone() }
    private val restore = action(R.string.toolbar_restore) { order?.let { commit(it.restored()) } }
    private val heading = TextView(context).apply {
        setText(R.string.toolbar_editor_title)
        textSize = 14f
    }

    init {
        orientation = VERTICAL
        addView(preview, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, ROW_DP)))
        val titleRow = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 16f), 0, Ui.dp(context, 8f), 0)
            addView(heading, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(restore)
            addView(done)
        }
        addView(titleRow, LayoutParams(LayoutParams.MATCH_PARENT, Ui.dp(context, ACTION_DP)))
        addView(ScrollView(context).apply { addView(grid) }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
    }

    fun update(current: ToolStates) {
        if (current == states) return
        order?.let { show(it, current) } ?: run { states = current }
    }

    fun show(shown: ToolbarOrder, current: ToolStates = states) {
        order = shown
        states = current
        val palette = ThemeManager.keyboardPalette(context)
        paintSurface(palette.keyboardColor)
        val tint = palette.candidateText
        listOf(heading, restore, done).forEach { it.setTextColor(tint) }
        preview.show(shown.tools, states, shown.layout, shown::removable)
        grid.removeAllViews()
        shown.arrangeable.forEach { grid.addView(gridCell(it, shown, tint)) }
    }

    private fun commit(changed: ToolbarOrder) {
        if (changed.saved == order?.saved) {
            order?.let { show(it) }
            return
        }
        show(changed)
        listener?.onChanged(changed.saved)
    }

    private fun action(label: Int, onClick: () -> Unit): TextView {
        val padding = Ui.dp(context, 12f)
        return TextView(context).apply {
            setText(label)
            textSize = 14f
            typeface = Ui.medium(context)
            gravity = Gravity.CENTER
            setPadding(padding, 0, padding, 0)
            minWidth = Ui.dp(context, ACTION_DP)
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { onClick() }
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT)
        }
    }

    private fun onBarBlock() = InsetDrawable(
        GradientDrawable().apply {
            cornerRadius = Ui.dp(context, BLOCK_RADIUS_DP).toFloat()
            setColor(ThemeManager.keyboardPalette(context).keyPressHighlight)
        },
        Ui.dp(context, BLOCK_INSET_DP)
    )

    private fun gridCell(tool: ToolbarTool, shown: ToolbarOrder, tint: Int): View {
        val onBar = tool in shown.tools
        val name = context.getString(tool.title)
        val icon = ImageView(context).apply {
            setImageDrawable(ToolDrawable(context, tool.face(states).icon))
            setColorFilter(tint)
        }
        val label = TextView(context).apply {
            text = name
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(tint)
        }
        return LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            contentDescription = name
            isSelected = onBar
            alpha = if (!onBar && shown.full && tool != ToolbarTool.EMOJI) DIMMED else 1f
            if (onBar) background = onBarBlock()
            addView(icon)
            addView(label)
            setOnClickListener {
                val current = order ?: return@setOnClickListener
                current.toggle(tool)?.let(::commit) ?: listener?.onFull()
            }
            layoutParams = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            ).apply {
                width = 0
                height = Ui.dp(context, GRID_CELL_DP)
            }
        }
    }
}
