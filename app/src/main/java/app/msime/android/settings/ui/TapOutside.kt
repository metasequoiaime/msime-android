/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.graphics.Rect
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText

class TapOutside(private val field: EditText, private val bar: View, private val list: View) {
    private var listAt = 0
    private var outside = false

    fun watch(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                listAt = list.scrollY
                outside = field.hasFocus() && !holds(bar, event.rawX, event.rawY)
            }

            MotionEvent.ACTION_MOVE -> if (list.scrollY != listAt) outside = false

            MotionEvent.ACTION_UP -> if (outside) field.post(::leave)

            else -> outside = false
        }
    }

    private fun holds(view: View, x: Float, y: Float): Boolean {
        val place = IntArray(2)
        view.getLocationOnScreen(place)
        return Rect(place[0], place[1], place[0] + view.width, place[1] + view.height).contains(x.toInt(), y.toInt())
    }

    private fun leave() {
        field.clearFocus()
        field.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }
}
