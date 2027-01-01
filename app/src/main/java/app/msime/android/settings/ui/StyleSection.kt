/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.content.Context
import android.view.View
import app.msime.android.R
import app.msime.android.settings.KeyboardStyle
import app.msime.android.settings.KeyboardStyles
import com.google.android.material.snackbar.Snackbar

private const val UNDO_MILLIS = 10_000

class StyleSection(
    private val context: Context,
    private val styles: KeyboardStyles,
    private val anchor: View,
    private val written: (String) -> CharSequence,
    private val reread: () -> Unit
) {
    private val cards = StyleCards(context, ::choose)
    private var offer: Snackbar? = null
    private val watching = styles.watch { offer?.dismiss() }
    val view: View get() = cards.view

    fun show() = cards.show(styles.current())

    fun leave() {
        styles.forget()
        offer?.dismiss()
    }

    fun close() = watching.close()

    private fun choose(style: KeyboardStyle) {
        val undo = styles.apply(style) ?: return
        reread()
        val said = context.getString(R.string.keyboard_style_applied, context.getString(style.title))
        offer = NoticeBar.make(anchor, written(said), UNDO_MILLIS)
            .setAction(written(context.getString(R.string.keyboard_style_undo))) {
                undo.undo()
                reread()
            }
            .also { it.show() }
    }
}
