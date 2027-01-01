/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.keyboard.CandidateStyle
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.ExpandedCandidateView
import app.msime.android.keyboard.LiftSpace
import app.msime.android.keyboard.TopRowHeight
import app.msime.android.panels.ToolbarEditorView
import app.msime.android.settings.CandidateStyleSettings
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings

class KeyboardChrome(
    settings: SettingsStore,
    engine: () -> MsimeEngine,
    private val host: Host,
    softKeys: () -> Boolean
) {
    interface Host {
        fun ready(): Boolean

        fun talking(): Boolean = false

        fun refresh()

        fun toolbarBuilt(toolbar: ViewGroup)

        fun openMenu()

        fun openSettings()

        fun openTranslation() {}

        fun openDictionary()

        fun openClipboard()
        fun openPhrases() = openClipboard()

        fun openEmoji()

        fun openSymbols()

        fun openKeyboardSwitcher()

        fun restyle()

        fun closePanels()

        fun hideKeyboard()

        fun marksChanged() {}
    }

    private val toolbarSettings = ToolbarSettings(settings)
    private val styleSettings = CandidateStyleSettings(settings)
    private val styleStore = settings
    private var root: View? = null

    val swipe = ChromeSwipeSymbols(settings, engine, host)
    val oneHanded = ChromeOneHanded(toolbarSettings) { toolbar.follow() }
    val adjust = ChromeAdjust(settings, engine, host, softKeys)
    val tools: ChromeTools = ChromeTools(settings, engine, host, swipe, oneHanded, adjust::open) { toolbar.shows(it) }
    val toolbar: ChromeToolbar = ChromeToolbar(toolbarSettings, engine, host, softKeys, tools::use)
    val menu = ChromeMenu(settings, host, tools)

    fun attach(root: View) {
        this.root = root
        oneHanded.attach(root)
        swipe.attach(root)
        tools.attach(root.context)
        menu.attach(root.context)
        toolbar.attach(root)
        adjust.attach(root)
        apply()
    }

    fun apply() {
        val current = root ?: return
        applyRowHeight(current)
        applyCandidateStyle(current)
        current.findViewById<LiftSpace>(R.id.lift_space).liftDp = liftDp(styleStore)
        oneHanded.apply()
        toolbar.show()
        host.toolbarBuilt(current.findViewById(R.id.toolbar))
    }

    private fun applyRowHeight(root: View) {
        val metrics = root.context.resources.displayMetrics
        val rowHeight = TopRowHeight.pixels(
            toolbarSettings.candidateBarHeightPercent(),
            metrics.heightPixels,
            metrics.density,
            root.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
            notesUnderCandidates(styleStore)
        )
        val strip: View = root.findViewById(R.id.top_strip)
        strip.layoutParams = strip.layoutParams.apply { height = rowHeight }
        root.findViewById<ToolbarEditorView>(R.id.toolbar_editor).rowHeight = rowHeight
    }

    private fun applyCandidateStyle(root: View) {
        val style = CandidateStyle(
            fontSizeSp = styleSettings.fontSizeSp(),
            textColor = styleSettings.textColor(),
            firstTextColor = styleSettings.firstTextColor(),
            firstBackground = styleSettings.firstBackground(),
            swipePaging = styleSettings.swipePaging()
        )
        root.findViewById<CandidateView>(R.id.candidate_view).style = style
        root.findViewById<CandidateView>(R.id.next_words).style = style
        root.findViewById<ExpandedCandidateView>(R.id.expanded_container).style = style
    }
}
