/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.paintPanel

@SuppressLint("ViewConstructor")
class TranslateBoxView(context: Context, private val listener: Listener) : LinearLayout(context) {
    interface Listener {
        fun onBack()

        fun onSource()

        fun onTarget()

        fun onSwap()

        fun onClear()

        fun onRetry()

        fun onEdited()
    }

    class Notice(val text: String, val buttons: List<Pair<String, () -> Unit>>)

    enum class Progress { NONE, WORKING, FAILED }

    private val palette = ThemeManager.keyboardPalette(context)
    private val regular = ThemeManager.keyboardTypeface(context, false)
    private val medium = ThemeManager.keyboardTypeface(context, true)
    private val sideways = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val source = language(listener::onSource)
    private val target = language(listener::onTarget)
    private val clear = icon(R.drawable.ic_design_close, R.string.translate_clear, CLEAR_ICON, listener::onClear)
    private val spinner = ProgressBar(context)
    private val retry = pill(R.string.translate_retry, false, listener::onRetry)
    private val languages = LinearLayout(context)
    private val row = LinearLayout(context)
    private val notice = LinearLayout(context)

    val field: EditText = Field(context)

    init {
        orientation = if (sideways) HORIZONTAL else VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        paintPanel(palette.keyboardColor)
        fillLanguages()
        fillRow()
        notice.orientation = if (sideways) HORIZONTAL else VERTICAL
        notice.gravity = Gravity.CENTER_VERTICAL
        notice.setPadding(dp(NOTICE_INSET), dp(GAP), dp(NOTICE_INSET), 0)
        val share = if (sideways) 1f else 0f
        addView(languages, LayoutParams(if (sideways) 0 else MATCH, dp(LANGUAGE_ROW), share))
        addView(row, LayoutParams(if (sideways) 0 else MATCH, dp(FIELD_ROW), share))
        addView(notice, LayoutParams(MATCH, WRAP))
        notice.visibility = GONE
        show(Progress.NONE)
    }

    val matchesTheme: Boolean
        get() = looks(palette, regular) ==
            looks(ThemeManager.keyboardPalette(context), ThemeManager.keyboardTypeface(context, false))

    private fun looks(palette: ThemeManager.Palette, font: Typeface) = listOf(
        palette.keyboardColor,
        palette.keyBackground,
        palette.keyText,
        palette.candidateComment,
        palette.altKeyBackground,
        palette.altKeyText,
        palette.activeBackground,
        palette.activeForeground,
        palette.keyPressHighlight,
        font
    )

    fun showLanguages(from: String, to: String) {
        source.text = from
        source.contentDescription = context.getString(R.string.translate_from, from)
        target.text = to
        target.contentDescription = context.getString(R.string.translate_to, to)
    }

    fun show(progress: Progress) {
        spinner.visibility = if (progress == Progress.WORKING) VISIBLE else GONE
        retry.visibility = if (progress == Progress.FAILED) VISIBLE else GONE
    }

    fun explain(said: Notice?) {
        notice.removeAllViews()
        notice.visibility = if (said == null) GONE else VISIBLE
        languages.visibility = if (said == null) VISIBLE else GONE
        row.visibility = languages.visibility
        if (said == null) return
        val words = TextView(context)
        style(words, NOTICE_SP, palette.keyText)
        words.text = said.text
        words.setLineSpacing(0f, NOTICE_LEADING)
        words.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        notice.addView(words, LayoutParams(if (sideways) 0 else MATCH, WRAP, if (sideways) 1f else 0f))
        val buttons = LinearLayout(context)
        buttons.gravity = Gravity.CENTER_VERTICAL or Gravity.END
        said.buttons.forEachIndexed { index, (name, run) ->
            val button = pill(name, index == said.buttons.lastIndex, run)
            buttons.addView(button, LayoutParams(WRAP, dp(PILL_HEIGHT)).also { it.marginStart = dp(GAP * 2) })
        }
        notice.addView(buttons, LayoutParams(if (sideways) WRAP else MATCH, dp(BUTTON_ROW)))
    }

    private fun fillLanguages() {
        languages.gravity = Gravity.CENTER_VERTICAL
        languages.setPadding(dp(ROW_INSET), 0, dp(ROW_INSET), 0)
        val back = icon(R.drawable.ic_design_arrow_back, R.string.translate_close, BACK_ICON, listener::onBack)
        val swap = icon(R.drawable.ic_translate_swap, R.string.translate_swap, SWAP_ICON, listener::onSwap)
        languages.addView(back, LayoutParams(dp(TOUCH), MATCH))
        languages.addView(centred(source), LayoutParams(0, MATCH, 1f))
        languages.addView(swap, LayoutParams(dp(TOUCH), MATCH))
        languages.addView(centred(target), LayoutParams(0, MATCH, 1f))
        if (!sideways) languages.addView(View(context), LayoutParams(dp(TOUCH), MATCH))
    }

    private fun fillRow() {
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(BOX_MARGIN), 0, dp(BOX_MARGIN), 0)
        val box = LinearLayout(context)
        box.gravity = Gravity.CENTER_VERTICAL
        box.background = round(palette.keyBackground, BOX_HEIGHT / 2f)
        box.addView(field, LayoutParams(0, MATCH, 1f))
        spinner.indeterminateTintList = ColorStateList.valueOf(palette.activeBackground)
        box.addView(spinner, LayoutParams(dp(SPINNER), dp(SPINNER)))
        box.addView(retry, LayoutParams(WRAP, dp(RETRY_HEIGHT)))
        box.addView(clear, LayoutParams(dp(BOX_HEIGHT), MATCH))
        row.addView(box, LayoutParams(MATCH, dp(BOX_HEIGHT)))
        clear.visibility = INVISIBLE
    }

    private fun language(run: () -> Unit) = TextView(context).also {
        dropDown(it)
        style(it, LANGUAGE_SP, palette.keyText)
        it.typeface = medium
        it.gravity = Gravity.CENTER_VERTICAL
        it.isSingleLine = true
        it.ellipsize = TextUtils.TruncateAt.END
        it.setPadding(dp(PILL_INSET), 0, dp(GAP), 0)
        it.background = touched(null, LANGUAGE_ROW / 2f)
        it.setOnClickListener { run() }
    }

    private fun dropDown(view: TextView) {
        val arrow = checkNotNull(context.getDrawable(R.drawable.ic_design_arrow_drop_down)).mutate()
        arrow.setTint(palette.candidateComment)
        arrow.setBounds(0, 0, dp(DROP_ICON), dp(DROP_ICON))
        view.setCompoundDrawablesRelative(null, null, arrow, null)
    }

    private fun centred(view: View) = FrameLayout(context).also {
        it.addView(view, FrameLayout.LayoutParams(WRAP, MATCH, Gravity.CENTER))
    }

    private fun pill(name: Int, strong: Boolean, run: () -> Unit) = pill(context.getString(name), strong, run)

    private fun pill(name: String, strong: Boolean, run: () -> Unit) = TextView(context).also {
        style(it, PILL_SP, if (strong) palette.activeForeground else palette.altKeyText)
        it.text = name
        it.typeface = medium
        it.gravity = Gravity.CENTER
        it.isSingleLine = true
        it.setPadding(dp(PILL_INSET), 0, dp(PILL_INSET), 0)
        val ground = if (strong) palette.activeBackground else palette.altKeyBackground
        it.background = touched(round(ground, PILL_HEIGHT / 2f), PILL_HEIGHT / 2f)
        it.setOnClickListener { run() }
    }

    private fun icon(image: Int, name: Int, size: Int, run: () -> Unit) = ImageButton(context).also {
        it.setImageResource(image)
        it.imageTintList = ColorStateList.valueOf(palette.candidateComment)
        it.contentDescription = context.getString(name)
        it.background = touched(null, TOUCH / 2f)
        it.scaleType = ImageView.ScaleType.FIT_CENTER
        it.minimumWidth = 0
        val across = ((if (size == CLEAR_ICON) BOX_HEIGHT else TOUCH) - size) / 2
        it.setPadding(dp(across), 0, dp(across), 0)
        it.setOnClickListener { run() }
    }

    private fun style(view: TextView, sp: Float, ink: Int) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        view.setTextColor(ink)
        view.typeface = regular
        view.includeFontPadding = false
    }

    private fun round(color: Int, radius: Float) = GradientDrawable().also {
        it.setColor(color)
        it.cornerRadius = dp(1) * radius
    }

    private fun touched(ground: Drawable?, radius: Float) =
        RippleDrawable(ColorStateList.valueOf(palette.keyPressHighlight), ground, round(-1, radius))

    private fun dp(value: Int): Int = Math.round(value * resources.displayMetrics.density)

    @SuppressLint("ViewConstructor")
    private inner class Field(context: Context) : BoxField(context, palette, FIELD_SP) {
        private var ready = false

        init {
            filters = arrayOf(InputFilter.LengthFilter(LONGEST))
            hintBesideCursor(context.getString(R.string.translate_hint))
            setPadding(dp(BOX_INSET), 0, dp(GAP), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(text: Editable) {
                    clear.visibility = if (text.isEmpty()) INVISIBLE else VISIBLE
                    listener.onEdited()
                }
            })
            ready = true
        }

        override fun onSelectionChanged(start: Int, end: Int) {
            super.onSelectionChanged(start, end)
            if (ready) listener.onEdited()
        }
    }

    companion object {
        const val LONGEST = 1000
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val LANGUAGE_ROW = 40
        private const val FIELD_ROW = 44
        private const val BUTTON_ROW = 44
        private const val TOUCH = 44
        private const val BOX_HEIGHT = 38
        private const val BOX_MARGIN = 8
        private const val BOX_INSET = 16
        private const val PILL_HEIGHT = 32
        private const val PILL_INSET = 14
        private const val RETRY_HEIGHT = 28
        private const val NOTICE_INSET = 16
        private const val ROW_INSET = 4
        private const val GAP = 4
        private const val SPINNER = 18
        private const val BACK_ICON = 22
        private const val SWAP_ICON = 20
        private const val DROP_ICON = 20
        private const val CLEAR_ICON = 17
        private const val LANGUAGE_SP = 14f
        private const val FIELD_SP = 16f
        private const val PILL_SP = 13.5f
        private const val NOTICE_SP = 13f
        private const val NOTICE_LEADING = 1.15f
    }
}

val EditText.composingRange: IntRange?
    get() {
        val start = BaseInputConnection.getComposingSpanStart(text)
        val end = BaseInputConnection.getComposingSpanEnd(text)
        return if (start in 0 until end) start until end else null
    }
