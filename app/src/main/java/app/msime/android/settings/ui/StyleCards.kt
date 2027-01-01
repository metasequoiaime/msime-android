/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.content.Context
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import app.msime.android.R
import app.msime.android.settings.KeyboardStyle
import app.msime.android.theme.Design
import app.msime.android.theme.Ui

private const val CARD_RADIUS_DP = 14f
private const val CARD_INSET_DP = 6f
private const val CARD_GAP_DP = 10f
private const val CHOSEN_STROKE_DP = 2f
private const val IDLE_STROKE_DP = 1f

class StyleCards(private val context: Context, private val choose: (KeyboardStyle) -> Unit) {
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val thumbnails = mutableMapOf<KeyboardStyle, SettingsPreview>()
    private val cards = KeyboardStyle.entries.associateWith(::card)
    private val custom = label(context.getString(R.string.keyboard_style_custom)).apply {
        id = R.id.keyboard_style_custom
        setPadding(0, Ui.dp(context, CARD_INSET_DP), 0, 0)
    }
    val view: View get() = column

    init {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        cards.values.forEachIndexed { index, card ->
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            if (index > 0) params.marginStart = Ui.dp(context, CARD_GAP_DP)
            row.addView(card, params)
        }
        val side = Ui.dp(context, Design.ROW_INSET_DP)
        column.setPadding(side, side, side, side)
        column.addView(row)
        column.addView(custom)
    }

    fun show(current: KeyboardStyle?) {
        val colors = Design.colors(context)
        cards.forEach { (style, card) ->
            val chosen = style == current
            card.isSelected = chosen
            card.background = Design.stroked(
                context,
                colors.surfaceContainerHigh,
                CARD_RADIUS_DP,
                if (chosen) CHOSEN_STROKE_DP else IDLE_STROKE_DP,
                if (chosen) colors.primary else colors.outlineVariant
            )
        }
        thumbnails.forEach { (style, thumbnail) -> thumbnail.showStyle(style.values) }
        custom.visibility = if (current == null) View.VISIBLE else View.GONE
    }

    private fun card(style: KeyboardStyle): View {
        val name = context.getString(style.title)
        val card = LinearLayout(context)
        card.id = when (style) {
            KeyboardStyle.CLASSIC -> R.id.keyboard_style_classic
            KeyboardStyle.METASEQUOIA -> R.id.keyboard_style_metasequoia
        }
        card.orientation = LinearLayout.VERTICAL
        card.gravity = Gravity.CENTER_HORIZONTAL
        val inset = Ui.dp(context, CARD_INSET_DP)
        card.setPadding(inset, inset, inset, inset)
        card.isClickable = true
        card.isFocusable = true
        card.contentDescription = name
        card.setOnClickListener { choose(style) }
        val drawn = LayoutInflater.from(context).inflate(R.layout.style_thumbnail, card, false)
        drawn.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        drawn.contentDescription = null
        thumbnails[style] = drawn as SettingsPreview
        card.addView(drawn)
        card.addView(View(context), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val title = label(name)
        title.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        card.addView(title)
        return card
    }

    private fun label(text: String) = TextView(context).apply {
        this.text = text
        textSize = Design.SUPPORTING_SP
        typeface = Ui.medium(context)
        gravity = Gravity.CENTER
        setTextColor(Design.colors(context).onSurface)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }
}
