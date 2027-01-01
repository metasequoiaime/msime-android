/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardView

class KeyMenus(private val popup: () -> KeyPopup?, private val keyboard: () -> KeyboardView?) {
    fun languages(items: List<KeyPopup.MenuItem>) {
        val target = popup() ?: return
        val view = keyboard() ?: return
        val globe = view.faceOnScreen(KeyAction.Language) ?: return target.showMenu(view, items)
        target.showMenuAtCorner(globe, items)
    }
}
