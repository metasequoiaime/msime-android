/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.editor

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import org.robolectric.Robolectric

private const val ASCII_END = 128

class TerminalModel(inputType: Int = InputType.TYPE_NULL) :
    EditorModel(
        Framework(
            name = "terminal",
            callLatency = 0,
            keyLatency = null,
            reportLatency = 0,
            coalescesReports = false,
            restartsOnAppEdit = false,
            keysFollowTrackedShift = false,
            basis = "TYPE_NULL view with BaseInputConnection(view, false): text arrives as key events, there is " +
                "no composing region and no text before the cursor"
        )
    ) {
    override val keepsAsciiMarks = true
    override val tellsTheKeyboard = false
    private val typed = StringBuilder()
    private val view = Screen(Robolectric.buildActivity(Activity::class.java).setup().get())
    override val info = EditorInfo().also {
        it.inputType = inputType
        it.imeOptions = EditorInfo.IME_ACTION_NONE
    }
    private val target = object : BaseInputConnection(view, false) {
        override fun commitText(text: CharSequence, newCursorPosition: Int): Boolean {
            if (text.length == 1 && text[0].code < ASCII_END) return super.commitText(text, newCursorPosition)
            editable?.clear()
            val now = SystemClock.uptimeMillis()
            receive(KeyEvent(now, text.toString(), KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            receive(event)
            return true
        }
    }

    override val connection: InputConnection = RemoteConnection(
        target,
        object : RemoteConnection.Wire {
            override fun write(call: String, apply: () -> Unit) {
                journal.add("call $call")
                app.post(apply)
            }

            override fun read() = app.flush()

            override fun key(event: KeyEvent) {
                journal.add("call sendKeyEvent ${event.action} ${event.keyCode}")
                app.post { app.post { receive(event) } }
            }

            override fun batch(opened: Boolean) = Unit
        }
    )

    override val text: String get() = typed.toString()

    override fun send() {
        sent.add(text)
        typed.clear()
    }

    override fun clearByApp() = typed.setLength(0)

    override fun receive(event: KeyEvent) {
        view.dispatchKeyEvent(event)
    }

    private inner class Screen(context: Context) : View(context) {
        @Suppress("DEPRECATION")
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            when {
                event.action == KeyEvent.ACTION_MULTIPLE -> typed.append(event.characters.orEmpty())
                event.action != KeyEvent.ACTION_DOWN -> return true
                event.keyCode == KeyEvent.KEYCODE_ENTER -> typed.append('\n')
                event.keyCode == KeyEvent.KEYCODE_DEL -> if (typed.isNotEmpty()) typed.deleteCharAt(typed.length - 1)
                event.unicodeChar != 0 -> typed.appendCodePoint(event.unicodeChar)
            }
            return true
        }
    }
}
