/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import app.msime.android.panels.ToolbarTool

sealed interface KeyAction {
    data class Letter(val char: Char) : KeyAction

    data class Digit(val digit: Char) : KeyAction

    sealed interface Grid : KeyAction

    data class Group(val letters: String) : Grid {
        val code: Char get() = letters.first()

        fun typed(gesture: Int): Char = when (gesture) {
            KeyboardLayouts.ACTION_SWIPE_LEFT -> letters.first().uppercaseChar()
            KeyboardLayouts.ACTION_SWIPE_RIGHT -> letters.last().uppercaseChar()
            else -> code
        }
    }

    data object Separator : Grid

    data class Punctuation(val ascii: Char) : KeyAction

    data class Zhuyin(val code: Char) : KeyAction

    data class Kana(val tap: Char, val held: Char) : KeyAction {
        fun typed(action: Int): Char = if (action == KeyboardLayouts.ACTION_LONG_PRESS) held else tap
    }

    data class Literal(val text: String) : KeyAction

    data class Code(val char: Char) : KeyAction

    data class Direct(val char: Char) : KeyAction

    data class Swiped(val key: KeyboardLayouts.Key, val gesture: Int, val typed: KeyAction) : KeyAction {
        val symbol: String
            get() = when (typed) {
                is Punctuation -> typed.ascii.toString()
                is Literal -> typed.text
                else -> ""
            }
    }

    data class Tool(val tool: ToolbarTool) : KeyAction

    data object ModeLetters : KeyAction

    data object Space : KeyAction

    data object Delete : KeyAction

    data object Enter : KeyAction

    data object Shift : KeyAction

    data object Language : KeyAction

    data object Symbols : KeyAction

    data object NumberPage : KeyAction

    data object NumberGrid : KeyAction

    data object SymbolLock : KeyAction

    data object Retype : KeyAction

    data object PanelSearch : KeyAction
}
