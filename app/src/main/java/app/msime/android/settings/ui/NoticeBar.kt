/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.msime.android.theme.Design
import app.msime.android.theme.Ui
import com.google.android.material.R as MaterialR
import com.google.android.material.snackbar.Snackbar

private const val RADIUS_DP = 20f
private const val STROKE_DP = 1f
private const val LIFT_DP = 6f
private const val SIDE_DP = 16f
private const val FOOT_DP = 16f

object NoticeBar {
    fun make(anchor: View, text: CharSequence, millis: Int): Snackbar {
        val bar = Snackbar.make(anchor, text, millis)
        val context = anchor.context
        val colors = Design.colors(context)
        val face = bar.view
        face.backgroundTintList = null
        face.background =
            Design.stroked(context, colors.surfaceContainerHighest, RADIUS_DP, STROKE_DP, colors.outlineVariant)
        face.elevation = Ui.dp(context, LIFT_DP).toFloat()
        (face.layoutParams as? ViewGroup.MarginLayoutParams)?.let {
            val side = Ui.dp(context, SIDE_DP)
            it.setMargins(side, 0, side, Ui.dp(context, FOOT_DP))
            face.layoutParams = it
        }
        bar.setTextColor(colors.onSurface)
        bar.setActionTextColor(colors.primary)
        face.findViewById<TextView>(MaterialR.id.snackbar_text).apply {
            typeface = Ui.regular(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Design.OPTION_TEXT_SP)
        }
        face.findViewById<TextView>(MaterialR.id.snackbar_action).apply {
            typeface = Ui.medium(context)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, Design.OPTION_TEXT_SP)
        }
        return bar
    }
}
