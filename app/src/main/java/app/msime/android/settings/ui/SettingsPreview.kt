/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.view.View
import app.msime.android.skin.Look

interface SettingsPreview {
    fun show(pending: Map<String, Int>)

    fun showStyle(values: Map<String, Any>)

    fun showSkin(dark: Boolean, selected: Look.Design?)

    fun reserve(tallest: Map<String, Int>)

    fun automaticHeightPercent(): Int

    fun tryOut(key: String, from: View)
}
