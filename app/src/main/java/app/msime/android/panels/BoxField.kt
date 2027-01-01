/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.EditText
import app.msime.android.R
import app.msime.android.theme.ThemeManager

@SuppressLint("ViewConstructor", "AppCompatCustomView")
open class BoxField(context: Context, palette: ThemeManager.Palette, sp: Float) : EditText(context) {
    init {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(palette.keyText)
        setHintTextColor(palette.candidateComment)
        typeface = ThemeManager.keyboardTypeface(context, false)
        includeFontPadding = false
        background = null
        inputType = InputType.TYPE_CLASS_TEXT or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
            InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        gravity = Gravity.CENTER_VERTICAL
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            textCursorDrawable = context.getDrawable(R.drawable.design_cursor)?.mutate()
                ?.also { it.setTint(palette.activeBackground) }
        }
        showSoftInputOnFocus = false
        isLongClickable = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            requestFocus()
            setSelection(getOffsetForPosition(event.x, event.y))
        }
        return true
    }
}
