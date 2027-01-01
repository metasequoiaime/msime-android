/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardView

fun KeyboardView.showLanguage(mode: Int, space: String = spaceLabel(mode)) = setLanguage(
    space,
    languageBadge(mode),
    mode == MsimeEngine.MODE_CHINESE,
    otherLanguageBadge(mode)
)

fun languageMenu(context: Context, choose: (Int) -> Unit, others: () -> Unit): List<KeyPopup.MenuItem> = listOf(
    R.string.language_chinese to MsimeEngine.MODE_CHINESE,
    R.string.language_japanese to MsimeEngine.MODE_JAPANESE,
    R.string.language_english to MsimeEngine.MODE_ENGLISH
).map { (name, mode) -> KeyPopup.MenuItem(context.getString(name)) { choose(mode) } } +
    KeyPopup.MenuItem(context.getString(R.string.language_other_keyboard), others)
