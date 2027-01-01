/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.keyboard.KeyboardView
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.paintPanel

data class PanelSearchPage(
    val typed: String,
    val hint: String,
    val scope: String,
    val items: List<Item> = emptyList(),
    val akin: List<Item> = emptyList(),
    val message: String = "",
    val shortcuts: List<Shortcut> = emptyList(),
    val firstIsNext: Boolean = false
) {
    data class Item(val text: String, val name: String)

    data class Shortcut(val label: String, val run: () -> Unit)
}

@SuppressLint("ViewConstructor")
class PanelSearchView(context: Context, private val listener: Listener) : LinearLayout(context) {
    interface Listener {
        fun onBack()

        fun onClear()

        fun onEdited(text: String, at: Int)

        fun onNextScope()

        fun onPick(text: String)
    }

    private val palette = ThemeManager.keyboardPalette(context)
    private val typeface = ThemeManager.keyboardTypeface(context, false)
    private var showing = false
    private val typed = Field(context)
    private val clear = icon(R.drawable.ic_design_close, R.string.panel_search_clear, CLEAR_ICON, listener::onClear)
    private val scope = pill(palette.altKeyBackground, palette.altKeyText)
    private val list = LinearLayout(context)
    private val strip = HorizontalScrollView(context)

    init {
        orientation = VERTICAL
        paintPanel(palette.keyboardColor)
        addView(field(), LayoutParams(MATCH, dp(FIELD_ROW)))
        list.gravity = Gravity.CENTER_VERTICAL
        list.setPadding(dp(STRIP_INSET), 0, dp(STRIP_INSET), 0)
        strip.isHorizontalScrollBarEnabled = false
        strip.isFillViewport = true
        strip.addView(list, ViewGroup.LayoutParams(WRAP, MATCH))
        addView(strip, LayoutParams(MATCH, 0, 1f))
    }

    fun attachKeys(keys: KeyboardView) = addView(keys, LayoutParams(MATCH, WRAP))

    fun takeCursor() = typed.requestFocus()

    fun moveCursor(at: Int) = typed.setSelection(at)

    fun show(page: PanelSearchPage, cursor: Int) {
        typed.hintBesideCursor(page.hint)
        showing = true
        typed.setText(page.typed)
        typed.setSelection(cursor)
        showing = false
        clear.visibility = if (page.typed.isEmpty()) INVISIBLE else VISIBLE
        scope.text = page.scope
        scope.contentDescription = context.getString(R.string.panel_search_scope, page.scope)
        list.removeAllViews()
        page.items.forEachIndexed { index, item -> list.addView(cell(item, page.firstIsNext && index == 0)) }
        if (page.message.isNotEmpty()) list.addView(message(page.message))
        if (page.items.isNotEmpty() && (page.akin.isNotEmpty() || page.shortcuts.isNotEmpty())) list.addView(divider())
        page.akin.forEach { list.addView(cell(it, false)) }
        page.shortcuts.forEach { list.addView(shortcut(it)) }
        strip.scrollTo(0, 0)
    }

    private fun field(): View {
        val row = LinearLayout(context)
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(ROW_INSET), 0, dp(ROW_INSET), 0)
        val back = icon(R.drawable.ic_design_arrow_back, R.string.panel_search_back, BACK_ICON, listener::onBack)
        row.addView(back, LayoutParams(dp(TOUCH), MATCH))
        row.addView(box(), LayoutParams(0, dp(PILL), 1f))
        scope.setOnClickListener { listener.onNextScope() }
        row.addView(scope, LayoutParams(WRAP, dp(PILL)).also { it.marginStart = dp(GAP) })
        return row
    }

    private fun box(): View {
        val box = LinearLayout(context)
        box.gravity = Gravity.CENTER_VERTICAL
        box.background = round(palette.keyBackground, PILL / 2f)
        val glass = ImageView(context)
        glass.setImageResource(R.drawable.ic_design_search)
        glass.imageTintList = ColorStateList.valueOf(palette.candidateComment)
        box.addView(glass, LayoutParams(dp(GLASS), dp(GLASS)).also { it.marginStart = dp(BOX_INSET) })
        box.addView(typed, LayoutParams(0, MATCH, 1f).also { it.marginStart = dp(GAP * 2) })
        box.addView(clear, LayoutParams(dp(PILL), MATCH))
        return box
    }

    private fun cell(item: PanelSearchPage.Item, next: Boolean): View {
        val cell = LinearLayout(context)
        cell.orientation = VERTICAL
        cell.gravity = Gravity.CENTER
        cell.minimumWidth = dp(CELL_WIDTH)
        cell.setPadding(dp(CELL_INSET), 0, dp(CELL_INSET), 0)
        val ink = if (next) palette.accentKeyText else palette.keyText
        cell.addView(TextView(context).also { styled(it, item.text, GLYPH_SP, ink) }, LayoutParams(WRAP, WRAP))
        if (item.name.isNotEmpty()) {
            val name = TextView(context)
            val quiet = if (next) ColorUtils.setAlphaComponent(ink, NAME_ALPHA) else palette.candidateComment
            styled(name, item.name, NAME_SP, quiet)
            name.maxWidth = dp(NAME_WIDTH)
            name.ellipsize = TextUtils.TruncateAt.END
            cell.addView(name, LayoutParams(WRAP, WRAP))
        }
        cell.background = touched(if (next) round(palette.accentKeyBackground, CELL_RADIUS) else null, CELL_RADIUS)
        cell.contentDescription = item.name.ifEmpty { item.text }
        cell.layoutParams = LayoutParams(WRAP, dp(CELL_HEIGHT))
        cell.setOnClickListener { listener.onPick(item.text) }
        return cell
    }

    private fun shortcut(shortcut: PanelSearchPage.Shortcut): View {
        val view = pill(palette.keyBackground, palette.keyText)
        view.text = shortcut.label
        view.setOnClickListener { shortcut.run() }
        view.layoutParams = LayoutParams(WRAP, dp(SHORTCUT)).also { it.marginStart = dp(GAP) }
        return view
    }

    private fun message(text: String) = TextView(context).also {
        styled(it, text, MESSAGE_SP, palette.candidateComment)
        it.setPadding(dp(BOX_INSET), 0, dp(GAP * 2), 0)
        it.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    private fun divider() = View(context).also {
        it.setBackgroundColor(ColorUtils.setAlphaComponent(palette.candidateComment, DIVIDER_ALPHA))
        it.layoutParams = LayoutParams(dp(1), dp(DIVIDER)).also { line ->
            line.marginStart = dp(GAP + 1)
            line.marginEnd = dp(GAP + 1)
        }
    }

    private fun pill(ground: Int, ink: Int) = TextView(context).also {
        styled(it, "", PILL_SP, ink)
        it.gravity = Gravity.CENTER
        it.setPadding(dp(BOX_INSET), 0, dp(BOX_INSET), 0)
        it.background = touched(round(ground, PILL / 2f), PILL / 2f)
    }

    private fun icon(image: Int, name: Int, size: Int, run: () -> Unit) = ImageButton(context).also {
        it.setImageResource(image)
        it.imageTintList = ColorStateList.valueOf(palette.candidateComment)
        it.contentDescription = context.getString(name)
        it.background = touched(null, TOUCH / 2f)
        it.scaleType = ImageView.ScaleType.FIT_CENTER
        it.minimumWidth = 0
        val across = if (size == CLEAR_ICON) (PILL - size) / 2 else (TOUCH - size) / 2
        it.setPadding(dp(across), 0, dp(across), 0)
        it.setOnClickListener { run() }
    }

    private fun styled(view: TextView, text: String, sp: Float, ink: Int) {
        style(view, sp)
        view.text = text
        view.isSingleLine = true
        view.setTextColor(ink)
    }

    private fun style(view: TextView, sp: Float) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        view.typeface = typeface
        view.includeFontPadding = false
    }

    private fun round(color: Int, radius: Float) = GradientDrawable().also {
        it.setColor(color)
        it.cornerRadius = dp(1) * radius
    }

    private fun touched(ground: Drawable?, radius: Float) =
        RippleDrawable(ColorStateList.valueOf(palette.keyPressHighlight), ground, round(-1, radius))

    @SuppressLint("ViewConstructor")
    private inner class Field(context: Context) : BoxField(context, palette, QUERY_SP) {
        private var ready = false

        init {
            setPadding(0, 0, 0, 0)
            ready = true
        }

        override fun onSelectionChanged(start: Int, end: Int) {
            super.onSelectionChanged(start, end)
            if (ready && !showing) listener.onEdited(text.toString(), end)
        }
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    companion object {
        const val FIELD_ROW = 48
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val TOUCH = 44
        private const val PILL = 38
        private const val SHORTCUT = 32
        private const val GLASS = 18
        private const val BACK_ICON = 22
        private const val CLEAR_ICON = 17
        private const val ROW_INSET = 4
        private const val STRIP_INSET = 3
        private const val BOX_INSET = 12
        private const val GAP = 4
        private const val CELL_WIDTH = 50
        private const val CELL_HEIGHT = 46
        private const val CELL_INSET = 7
        private const val CELL_RADIUS = 12f
        private const val NAME_WIDTH = 74
        private const val DIVIDER = 22
        private const val DIVIDER_ALPHA = 0x50
        private const val NAME_ALPHA = 0xD0
        private const val QUERY_SP = 15.5f
        private const val GLYPH_SP = 20f
        private const val NAME_SP = 10f
        private const val PILL_SP = 13.5f
        private const val MESSAGE_SP = 13.5f
    }
}
