/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import app.msime.android.keyboard.OneHanded
import app.msime.android.panels.ToolStates
import app.msime.android.panels.ToolbarLayout
import app.msime.android.panels.ToolbarOrder
import app.msime.android.panels.ToolbarRules
import app.msime.android.panels.ToolbarTool
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.ToolbarSettings

fun storedToolbar(settings: ToolbarSettings): ToolbarOrder {
    val layout = if (settings.freeOrder()) ToolbarLayout.FREE else ToolbarLayout.FIXED
    val factory = when (layout) {
        ToolbarLayout.FIXED -> SettingKeys.AndroidToolbarItems.DEFAULT
        ToolbarLayout.FREE -> ToolbarSettings.FREE_DEFAULT
    }
    val capacity = SettingKeys.AndroidToolbarItems.MAX_ITEMS - ToolbarTool.entries.count { it.fixed }
    val rules = ToolbarRules(factory, capacity, layout, settings.microphoneOnToolbar())
    return ToolbarOrder.of(settings.toolbarItems(), rules)
}

fun ToolbarSettings.toolStates() = ToolStates(
    traditional = traditional(),
    chinesePunctuation = chinesePunctuation(),
    fullWidth = fullWidth(),
    oneHanded = OneHanded.of(oneHanded())
)
