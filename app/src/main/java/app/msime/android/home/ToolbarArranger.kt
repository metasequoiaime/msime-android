/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.msime.android.R
import app.msime.android.panels.ToolStates
import app.msime.android.panels.ToolbarOrder
import app.msime.android.panels.ToolbarTool
import app.msime.android.panels.ToolbarView
import app.msime.android.panels.picture
import app.msime.android.panels.toolbarMicrophone
import app.msime.android.theme.Design
import app.msime.android.theme.DesignRows
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import app.msime.android.theme.designChip
import app.msime.android.theme.paintSurface
import com.google.android.material.chip.ChipGroup
import kotlin.math.roundToInt

private const val PREVIEW_HEIGHT_DP = 52f
private const val PREVIEW_RADIUS_DP = 16f
private const val PREVIEW_INSET_DP = 14f
private const val TOOL_ROW_DP = 50f
private const val HANDLE_DP = 48f
private const val HANDLE_GLYPH_DP = 20f
private const val TOOL_GLYPH_DP = 21f
private const val LIFTED_RADIUS_DP = 14f
private const val LIFTED_Z_DP = 6f

class ToolbarArranger(
    private val context: Context,
    private var order: ToolbarOrder,
    private var states: ToolStates,
    private var microphone: Boolean,
    private val changed: (ToolbarOrder) -> Unit,
    private val full: () -> Unit
) {
    private val card = Ui.card(context)
    private val inner = card.getChildAt(0) as LinearLayout
    private val preview = FrameLayout(context)
    private val list = LinearLayout(context)
    private val spare = ChipGroup(context)
    private var dragging = false
    private val restore = Ui.button(context, context.getString(R.string.toolbar_restore), true)
    val view: View get() = card

    init {
        inner.showDividers = LinearLayout.SHOW_DIVIDER_NONE
        val inset = Ui.dp(context, PREVIEW_INSET_DP)
        val bar = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(context, PREVIEW_HEIGHT_DP))
        bar.setMargins(inset, inset, inset, Ui.dp(context, Design.ROW_VERTICAL_DP))
        preview.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        preview.clipToOutline = true
        preview.outlineProvider = RoundedOutline(Ui.dp(context, PREVIEW_RADIUS_DP).toFloat())
        inner.addView(preview, bar)
        list.orientation = LinearLayout.VERTICAL
        list.clipChildren = false
        list.dividerDrawable = inner.dividerDrawable
        list.showDividers = LinearLayout.SHOW_DIVIDER_BEGINNING or LinearLayout.SHOW_DIVIDER_MIDDLE
        inner.addView(list)
        val gap = Ui.dp(context, Design.CHIP_GAP_DP)
        spare.chipSpacingHorizontal = gap
        spare.chipSpacingVertical = 0
        val side = Ui.dp(context, Design.ROW_INSET_DP)
        spare.setPadding(side, Ui.dp(context, 4f), side, 0)
        inner.addView(spare)
        restore.setOnClickListener { commit(order.restored()) }
        val foot = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            Ui.dp(context, Design.BUTTON_HEIGHT_DP)
        )
        foot.setMargins(side, gap, side, side)
        inner.addView(restore, foot)
        show()
    }

    fun update(latest: ToolbarOrder, current: ToolStates, onToolbar: Boolean) {
        val same = latest.saved == order.saved && latest.layout == order.layout && latest.tools == order.tools
        if (same && current == states && onToolbar == microphone) return
        states = current
        microphone = onToolbar
        if (dragging) return
        order = latest
        show()
    }

    private fun commit(next: ToolbarOrder) {
        keep(next)
        show()
    }

    private fun keep(next: ToolbarOrder) {
        val differs = next.saved != order.saved
        order = next
        if (differs) changed(next)
    }

    private fun drop() {
        dragging = false
        card.post(::show)
    }

    private fun show() {
        showPreview()
        list.removeAllViews()
        order.tools.forEach { list.addView(row(it)) }
        spare.removeAllViews()
        order.arrangeable.filterNot { it in order.tools }.forEach { spare.addView(chip(it)) }
        val changed = order.ids != order.restored().ids
        restore.visibility = if (changed) View.VISIBLE else View.GONE
        spare.setPadding(
            spare.paddingLeft,
            spare.paddingTop,
            spare.paddingRight,
            if (changed) 0 else Ui.dp(context, Design.CHIP_TOUCH_GAP_DP)
        )
    }

    private fun showPreview() {
        val palette = ThemeManager.keyboardPalette(context)
        val bar = ToolbarView(context)
        bar.show(order.placed, palette.candidateText, states, order.layout)
        if (microphone) bar.microphone(toolbarMicrophone(context))
        val cover = View(context)
        cover.isClickable = true
        cover.isFocusable = false
        preview.removeAllViews()
        preview.paintSurface(palette.keyboardColor)
        preview.addView(bar)
        preview.addView(cover)
    }

    private fun chip(tool: ToolbarTool): View {
        val name = context.getString(tool.title)
        val chip = designChip(context, name, false) {}
        chip.isCheckable = false
        chip.contentDescription = name
        chip.setEnsureMinTouchTargetSize(true)
        chip.chipIcon = context.getDrawable(R.drawable.ic_design_add)
        chip.chipIconTint = ColorStateList.valueOf(Design.colors(context).onSurfaceVariant)
        chip.isChipIconVisible = true
        chip.setOnClickListener { order.toggle(tool)?.let(::commit) ?: full() }
        return chip
    }

    private fun row(tool: ToolbarTool): View {
        val colors = Design.colors(context)
        val name = context.getString(tool.title)
        val row = LinearLayout(context)
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = Ui.dp(context, TOOL_ROW_DP)
        val edge = Ui.dp(context, 6f)
        row.setPadding(edge, 0, edge, 0)
        row.contentDescription = context.getString(R.string.toolbar_item_on_bar, name)
        row.isFocusable = true
        row.accessibilityDelegate = actions(tool)
        val handle = glyph(R.drawable.ic_design_drag_indicator, HANDLE_GLYPH_DP)
        handle.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(handle, square(HANDLE_DP))
        val icon = ImageView(context)
        icon.setImageDrawable(tool.picture(context, states))
        icon.setColorFilter(colors.primary)
        icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(icon, square(TOOL_GLYPH_DP).apply { marginEnd = Ui.dp(context, 14f) })
        val title = TextView(context)
        title.text = name
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, Design.ROW_TITLE_SP)
        title.typeface = Ui.regular(context)
        title.setTextColor(colors.onSurface)
        title.includeFontPadding = false
        title.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        row.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(if (order.removable(tool)) remover(tool, name) else View(context), square(HANDLE_DP))
        drag(row, handle, tool)
        return row
    }

    private fun remover(tool: ToolbarTool, name: String): View {
        val remove = glyph(R.drawable.ic_design_close, HANDLE_GLYPH_DP)
        remove.contentDescription = context.getString(R.string.toolbar_remove_named, name)
        remove.background = Design.ripple(context, DesignRows.pressedTint(context), HANDLE_DP / 2f)
        remove.setOnClickListener { order.toggle(tool)?.let(::commit) }
        return remove
    }

    private fun glyph(icon: Int, sizeDp: Float): ImageView {
        val view = ImageView(context)
        view.setImageResource(icon)
        view.setColorFilter(Design.colors(context).onSurfaceVariant)
        val inset = Ui.dp(context, (HANDLE_DP - sizeDp) / 2f)
        view.setPadding(inset, inset, inset, inset)
        return view
    }

    private fun square(dp: Float) = LinearLayout.LayoutParams(Ui.dp(context, dp), Ui.dp(context, dp))

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(row: View, handle: View, tool: ToolbarTool) {
        var from = 0f
        var target = 0
        handle.setOnTouchListener { _, event ->
            val slot = list.indexOfChild(row)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    from = event.rawY
                    target = slot
                    dragging = true
                    row.parent.requestDisallowInterceptTouchEvent(true)
                    lift(row)
                }

                MotionEvent.ACTION_MOVE -> {
                    val moved = (event.rawY - from).coerceIn(
                        -row.top.toFloat(),
                        (list.height - row.bottom).toFloat()
                    )
                    row.translationY = moved
                    target = (slot + (moved / row.height).roundToInt()).coerceIn(0, list.childCount - 1)
                    makeRoom(row, slot, target)
                }

                MotionEvent.ACTION_UP -> {
                    keep(order.move(tool, target))
                    drop()
                }

                MotionEvent.ACTION_CANCEL -> drop()
            }
            true
        }
    }

    private fun lift(row: View) {
        row.background = Design.rounded(context, Design.colors(context).surfaceContainerHighest, LIFTED_RADIUS_DP)
        row.translationZ = Ui.dp(context, LIFTED_Z_DP).toFloat()
    }

    private fun makeRoom(row: View, from: Int, to: Int) {
        val gap = Ui.dp(context, Design.ROW_GAP_DP)
        for (slot in 0 until list.childCount) {
            val other = list.getChildAt(slot)
            if (other === row) continue
            val shift = when (slot) {
                in (from + 1)..to -> -(row.height + gap)
                in to until from -> row.height + gap
                else -> 0
            }
            other.animate().translationY(shift.toFloat())
        }
    }

    private fun actions(tool: ToolbarTool) = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            listOf(
                R.id.toolbar_move_left to R.string.toolbar_move_up,
                R.id.toolbar_move_right to R.string.toolbar_move_down
            ).forEach { (id, label) ->
                info.addAction(AccessibilityNodeInfo.AccessibilityAction(id, context.getString(label)))
            }
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
            val step = when (action) {
                R.id.toolbar_move_left -> -1
                R.id.toolbar_move_right -> 1
                else -> return super.performAccessibilityAction(host, action, args)
            }
            commit(order.move(tool, order.tools.indexOf(tool) + step))
            list.getChildAt(order.tools.indexOf(tool))
                ?.performAccessibilityAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
            return true
        }
    }
}

private class RoundedOutline(private val radius: Float) : android.view.ViewOutlineProvider() {
    override fun getOutline(view: View, outline: android.graphics.Outline) =
        outline.setRoundRect(0, 0, view.width, view.height, radius)
}
