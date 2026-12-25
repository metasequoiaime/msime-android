/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

class EditorGateway(
    private val connection: () -> InputConnection?,
    private val info: () -> EditorInfo?,
    private val onCommitted: (String) -> Unit = {}
) {
    val connected: Boolean
        get() = connection() != null

    fun commit(text: String): Boolean {
        val target = connection() ?: return false
        target.commitText(text, 1)
        onCommitted(text)
        return true
    }

    fun paste(typedBefore: String, pasted: String) {
        val target = connection() ?: return
        target.commitText(typedBefore + pasted, 1)
        if (typedBefore.isNotEmpty()) onCommitted(typedBefore)
    }

    fun compose(preedit: String): Boolean = connection()?.setComposingText(preedit, 1) == true

    fun finishComposing() {
        connection()?.finishComposingText()
    }

    fun deleteBefore() {
        connection()?.deleteSurroundingText(1, 0)
    }

    fun textBefore(): CharSequence? = connection()?.getTextBeforeCursor(2, 0)

    fun cursor(): Int? = connection()?.getExtractedText(ExtractedTextRequest(), 0)
        ?.let { it.startOffset + it.selectionStart }

    fun moveLeft() = tap(KeyEvent.KEYCODE_DPAD_LEFT)

    fun moveRight() = tap(KeyEvent.KEYCODE_DPAD_RIGHT)

    fun enter() {
        val target = connection() ?: return
        val options = info()?.imeOptions ?: EditorInfo.IME_ACTION_NONE
        val action = options and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            target.performEditorAction(action)
        } else {
            tap(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun tap(code: Int) {
        val target = connection() ?: return
        target.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        target.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}
