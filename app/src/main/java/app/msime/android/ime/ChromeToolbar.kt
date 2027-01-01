/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.View
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.home.ToolbarSettingsActivity
import app.msime.android.home.storedToolbar
import app.msime.android.home.toolStates
import app.msime.android.panels.ToolbarEditorView
import app.msime.android.panels.ToolbarLayout
import app.msime.android.panels.ToolbarTool
import app.msime.android.panels.ToolbarView
import app.msime.android.settings.ToolbarSettings
import app.msime.android.theme.ThemeManager

class ChromeToolbar(
    private val settings: ToolbarSettings,
    private val engine: () -> MsimeEngine,
    private val host: KeyboardChrome.Host,
    private val softKeys: () -> Boolean,
    private val use: (ToolbarTool) -> Unit
) {
    private class Views(root: View) {
        val panelRoot: View = root.findViewById(R.id.panel_root)
        val toolbar: ToolbarView = root.findViewById(R.id.toolbar)
        val editor: ToolbarEditorView = root.findViewById(R.id.toolbar_editor)
    }

    private var shownLayout = ToolbarLayout.FIXED
    private var views: Views? = null
    private var watching: AutoCloseable? = null

    fun attach(root: View) {
        val attached = Views(root)
        views = attached
        watching?.close()
        watching = settings.watch(::follow)
        attached.toolbar.listener = object : ToolbarView.Listener {
            override fun onMenu() = host.openMenu()

            override fun onTool(tool: ToolbarTool) = use(tool)

            override fun onEdit() = openEditor()
        }
        attached.editor.listener = object : ToolbarEditorView.Listener {
            override fun onChanged(ids: List<String>) {
                settings.setToolbarItems(ids)
                show()
            }

            override fun onFull() {
                root.context.toast(root.context.getString(R.string.toolbar_full))
            }

            override fun onDone() {
                closeEditor()
            }
        }
    }

    fun show() {
        val current = views ?: return
        val order = order()
        shownLayout = order.layout
        current.toolbar.show(
            order.placed,
            ThemeManager.keyboardPalette(current.toolbar.context).icon,
            settings.toolStates(),
            order.layout
        )
    }

    fun shows(tool: ToolbarTool): Boolean {
        val toolbar = views?.toolbar ?: return false
        return toolbar.isShown && tool in toolbar.tools
    }

    fun follow() {
        val current = views ?: return
        val order = order()
        if (order.placed != current.toolbar.tools || order.layout != shownLayout) return show()
        val states = settings.toolStates()
        current.toolbar.update(states)
        current.editor.update(states)
    }

    fun openEditor() {
        val current = views ?: return
        if (!softKeys()) return current.editor.context.startScreen(ToolbarSettingsActivity::class.java)
        if (!host.ready() || host.talking()) return
        if (engine().composing()) {
            current.editor.context.toast(current.editor.context.getString(R.string.toolbar_edit_composing))
            return
        }
        host.closePanels()
        current.editor.show(order(), settings.toolStates())
        current.panelRoot.visibility = View.INVISIBLE
        current.editor.visibility = View.VISIBLE
    }

    fun closeEditor(): Boolean {
        val current = views ?: return false
        if (current.editor.visibility != View.VISIBLE) return false
        current.editor.visibility = View.GONE
        current.panelRoot.visibility = View.VISIBLE
        return true
    }

    private fun order() = storedToolbar(settings)
}
