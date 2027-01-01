/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import app.msime.android.theme.Design
import app.msime.android.theme.Ui

internal class UpgradeNotices(
    private val activity: Activity,
    private val status: SetupStatus,
    private val decorate: (View) -> Unit
) {
    val top = column()
    val bottom = column()
    private val lookAgain = Runnable { refresh() }

    fun refresh() {
        stop()
        top.removeAllViews()
        ReleasedNoticeCard(activity, lookAgain).addTo(top)
        bottom.removeAllViews()
        val card = Ui.card(activity)
        val rows = card.getChildAt(0) as LinearLayout
        SingleEditionGuide(activity, ::refresh).addTo(rows)
        if (rows.childCount > 0) bottom.addView(card)
        decorate(top)
        decorate(bottom)
        spaceFromGroups()
    }

    fun spaceFromGroups() {
        val gap = Ui.dp(activity, Design.SECTION_TOP_DP)
        for (column in listOf(top, bottom)) {
            for (index in 0 until column.childCount) {
                val params = column.getChildAt(index).layoutParams as LinearLayout.LayoutParams
                val spaced = column === top && index == 0 && status.takesRoom
                params.topMargin = if (spaced) 0 else gap
                if (column === top) params.bottomMargin = gap
                column.getChildAt(index).layoutParams = params
            }
        }
    }

    fun stop() {
        top.removeCallbacks(lookAgain)
    }

    private fun column() = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
}
