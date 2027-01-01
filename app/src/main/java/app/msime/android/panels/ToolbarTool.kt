/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import app.msime.android.R

enum class ToolbarTool(val id: String, val title: Int) {
    SETTINGS("settings", R.string.tool_settings),
    TRAD("trad", R.string.tool_traditional),
    CLIPBOARD("clipboard", R.string.tool_clipboard),
    EMOJI("emoji", R.string.tool_emoji),
    PHRASES("phrases", R.string.tool_phrases),
    SYMBOLS("symbols", R.string.tool_symbols),
    PUNCT("punct", R.string.tool_punctuation),
    WIDTH("width", R.string.tool_width),
    ONE_HANDED("one_handed", R.string.tool_one_handed),
    DICTIONARY("dictionary", R.string.tool_dictionary),
    HIDE("hide", R.string.tool_hide),
    AI("ai", R.string.tool_ai),
    KEYBOARD("keyboard", R.string.tool_keyboards),
    RESIZE("resize", R.string.tool_resize),
    TRANSLATE("translate", R.string.tool_translate),
    SKIN("skin", R.string.design_page_skin),
    MENU("menu", R.string.tool_menu),
    MIC("mic", R.string.voice_mic);

    val anchor: Boolean get() = this == MENU || this == MIC || this == HIDE

    val fixed: Boolean get() = this == EMOJI || anchor

    companion object {
        val arrangeable = entries.filterNot { it.fixed }

        fun of(id: String): ToolbarTool? = entries.firstOrNull { it.id == id }
    }
}
