/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.TextView
import app.msime.android.R
import app.msime.android.theme.Design
import app.msime.android.theme.Ui

internal enum class SetupState { NOT_ENABLED, NOT_CURRENT, READY }

internal fun Context.setupState(): SetupState {
    val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    if (selected?.startsWith("$packageName/") == true) return SetupState.READY
    val enabled = inputMethodManager()?.enabledInputMethodList.orEmpty().any { it.packageName == packageName }
    return if (enabled) SetupState.NOT_CURRENT else SetupState.NOT_ENABLED
}

internal fun Context.openKeyboardList() = startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))

internal fun Context.pickKeyboard() {
    inputMethodManager()?.showInputMethodPicker()
}

private fun Context.inputMethodManager() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?

internal class SetupStatus(
    private val activity: Activity,
    private val slot: LinearLayout,
    private val decorate: (View) -> Unit
) {
    val takesRoom: Boolean get() = slot.visibility == View.VISIBLE

    var shown: SetupState? = null
        private set

    fun refresh() {
        val state = activity.setupState()
        if (state == shown) return
        shown = state
        slot.removeAllViews()
        slot.visibility = if (state == SetupState.READY) View.GONE else View.VISIBLE
        when (state) {
            SetupState.NOT_ENABLED -> show(R.string.setup_not_enabled, R.string.setup_enable) {
                activity.openKeyboardList()
            }

            SetupState.NOT_CURRENT -> show(R.string.setup_not_current, R.string.setup_switch) {
                activity.pickKeyboard()
            }

            SetupState.READY -> Unit
        }
        decorate(slot)
    }

    private fun show(message: Int, label: Int, action: () -> Unit) {
        val card = Ui.card(activity)
        val column = card.getChildAt(0) as LinearLayout
        column.showDividers = LinearLayout.SHOW_DIVIDER_NONE
        column.setPadding(
            Ui.dp(activity, Design.ROW_INSET_DP),
            Ui.dp(activity, 14f),
            Ui.dp(activity, Design.ROW_INSET_DP),
            Ui.dp(activity, 16f)
        )
        val text = TextView(activity)
        text.setText(message)
        text.typeface = Ui.medium(activity)
        text.setTextColor(Design.colors(activity).onSurface)
        text.setPadding(0, 0, 0, Ui.dp(activity, 10f))
        column.addView(text)
        val button = Ui.button(activity, activity.getString(label), false)
        button.setOnClickListener { action() }
        column.addView(button)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = Ui.dp(activity, Design.SECTION_TOP_DP)
        slot.addView(card, params)
    }
}
