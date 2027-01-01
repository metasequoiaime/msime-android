/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import app.msime.android.R
import app.msime.android.settings.LocalizedCatalog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import app.msime.android.settings.pageToast
import app.msime.android.settings.ui.SettingRows
import app.msime.android.settings.ui.TraditionalDisplay
import app.msime.android.theme.Design
import app.msime.android.theme.DesignRows
import app.msime.android.theme.Ui

private val PLACES = listOf(SettingKeys.AndroidVoiceKey.KEY, SettingKeys.AndroidToolbarLayout.KEY)

class ToolbarSettingsActivity : SubPageActivity() {
    override val showLargeTitle = true
    private var shown: ToolbarArranger? = null
    private var rows: SettingRows? = null

    override fun onResume() {
        super.onResume()
        rows?.refresh()
        follow()
    }

    private fun follow() {
        val settings = ToolbarSettings(SettingsStore(this))
        shown?.update(storedToolbar(settings), settings.toolStates(), settings.microphoneOnToolbar())
    }

    private fun placement(): View {
        val entries = LocalizedCatalog.entries(this).associateBy { it.key }
        val placed = SettingRows(this, TraditionalDisplay(this), emptyMap(), {}, { follow() })
        rows = placed
        val card = Ui.card(this)
        val inner = card.getChildAt(0) as LinearLayout
        PLACES.forEach { placed.add(inner, entries.getValue(it)) }
        (card.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, Design.CHIP_GAP_DP)
        return card
    }

    override fun content(): View {
        val settings = ToolbarSettings(SettingsStore(this))
        val arranger = ToolbarArranger(
            this,
            storedToolbar(settings),
            settings.toolStates(),
            settings.microphoneOnToolbar(),
            changed = { settings.setToolbarItems(it.saved) },
            full = { pageToast(R.string.toolbar_full) }
        )
        shown = arranger
        val page = LinearLayout(this)
        page.orientation = LinearLayout.VERTICAL
        val side = Ui.dp(this, Design.PAGE_INSET_DP)
        page.setPadding(side, 0, side, Ui.dp(this, Design.PAGE_BOTTOM_DP))
        page.addView(arranger.view)
        page.addView(placement())
        val note = DesignRows.bodyText(this, getString(R.string.one_handed_entry_note))
        DesignRows.lineHeight(note, Design.SUPPORTING_SP, 1.45f)
        val inset = Ui.dp(this, Design.SECTION_SIDE_DP)
        note.setPadding(inset, inset, inset, 0)
        page.addView(note)
        val scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        scroll.addView(page)
        return scroll
    }
}
