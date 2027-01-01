/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LeadingMarginSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.widget.EditText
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
            textCursorDrawable = GradientDrawable().also {
                it.setColor(palette.activeBackground)
                it.setSize(dp(CURSOR_WIDTH_DP), dp(CURSOR_HEIGHT_DP))
                it.cornerRadius = dp(CURSOR_WIDTH_DP) / 2f
            }
        }
        showSoftInputOnFocus = false
        isLongClickable = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
    }

    fun hintBesideCursor(text: String) {
        hint = SpannableString(text).also {
            it.setSpan(LeadingMarginSpan.Standard(dp(HINT_INSET_DP)), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP) {
            requestFocus()
            setSelection(getOffsetForPosition(event.x, event.y))
        }
        return true
    }

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    private companion object {
        const val CURSOR_WIDTH_DP = 2
        const val CURSOR_HEIGHT_DP = 22
        const val HINT_INSET_DP = 4
    }
}
