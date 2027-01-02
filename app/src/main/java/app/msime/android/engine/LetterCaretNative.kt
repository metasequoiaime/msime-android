/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.engine

import app.msime.android.core.MsimeEngine

fun MsimeEngine.letterCaret(): Int? = withHandle(LetterCaretNative::caret).takeIf { it >= 0 }

fun MsimeEngine.moveLetterCaret(delta: Int): Boolean = withHandle { LetterCaretNative.move(it, delta) }

private object LetterCaretNative {
    @JvmStatic external fun caret(handle: Long): Int

    @JvmStatic external fun move(handle: Long, delta: Int): Boolean
}
