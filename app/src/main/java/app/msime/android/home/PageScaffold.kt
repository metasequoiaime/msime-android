/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.msime.android.theme.Ui
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.card.MaterialCardView

internal fun AppCompatActivity.pageContent(title: String): LinearLayout {
    val root = LinearLayout(this)
    root.orientation = LinearLayout.VERTICAL
    root.fitsSystemWindows = true
    val toolbar = MaterialToolbar(this)
    toolbar.title = title
    toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
    toolbar.setNavigationOnClickListener { finish() }
    root.addView(toolbar)
    val content = LinearLayout(this)
    content.orientation = LinearLayout.VERTICAL
    val padding = Ui.dp(this, 16f)
    content.setPadding(padding, padding, padding, padding)
    val scroll = ScrollView(this)
    scroll.addView(content)
    root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    setContentView(root)
    return content
}

internal fun inner(card: MaterialCardView): LinearLayout = card.getChildAt(0) as LinearLayout

internal fun AppCompatActivity.note(parent: LinearLayout, message: String): View {
    val text = TextView(this)
    text.text = message
    text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
    text.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 6f))
    parent.addView(text)
    return text
}
