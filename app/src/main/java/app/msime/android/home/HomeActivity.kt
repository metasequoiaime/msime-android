/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 * Setup checklist layout adapted from fcitx5-android ui/setup/SetupFragment.kt.
 */
package app.msime.android.home

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.children
import app.msime.android.R
import app.msime.android.settings.HomeHints
import app.msime.android.settings.ui.RestylingActivity
import app.msime.android.settings.ui.TraditionalDisplay
import app.msime.android.theme.Design
import app.msime.android.theme.DesignColors
import com.google.android.material.appbar.MaterialToolbar
import kotlin.math.roundToInt

private const val STATE_AWAITING_ENABLE = "awaiting_enable"
private const val STATE_GREETED = "greeted"

class HomeActivity : RestylingActivity() {
    private lateinit var notices: LinearLayout
    private lateinit var legacy: LinearLayout
    private lateinit var setupLegacy: LinearLayout
    private val hints by lazy { HomeHints(this) }
    private var greeted = false
    private val display by lazy { TraditionalDisplay(this) }
    private val lookAgain = Runnable { refresh() }
    private var shown: SetupState? = null
    private var awaitingEnable = false
    private var watching: AutoCloseable? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        greeted = savedInstanceState?.getBoolean(STATE_GREETED) == true
        awaitingEnable = savedInstanceState?.getBoolean(STATE_AWAITING_ENABLE) == true
        notices = findViewById(R.id.home_notices)
        legacy = findViewById(R.id.home_legacy)
        setupLegacy = findViewById(R.id.setup_legacy)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        val colors = Design.colors(this)
        if (colors.light) toolbar.logo = LightAvatar(this, colors)
        toolbar.children.filterIsInstance<TextView>().forEach { it.includeFontPadding = false }
        toolbar.setNavigationIcon(R.drawable.ic_design_arrow_back)
        toolbar.setNavigationOnClickListener { finish() }
        findViewById<Button>(R.id.setup_button).setOnClickListener { advanceSetup() }
        bindComposer()
        findViewById<View>(R.id.swipe_hint_close).setOnClickListener { hints.swipeHintDone() }
        findViewById<View>(R.id.composer_emoji).setOnClickListener {
            findViewById<EditText>(R.id.test_input).requestFocus()
            getSystemService(InputMethodManager::class.java)?.showSoftInput(
                findViewById<EditText>(R.id.test_input),
                InputMethodManager.SHOW_IMPLICIT
            )
        }
    }

    private fun bindComposer() {
        val field = findViewById<EditText>(R.id.test_input)
        field.hint = getString(R.string.design_chat_placeholder)
        field.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15.5f)
        bindPracticeMessages(field)
        val message = findViewById<android.widget.TextView>(R.id.message_text1)
        val message2 = findViewById<android.widget.TextView>(R.id.message_text2)
        app.msime.android.theme.DesignRows.lineHeight(message, 15f, 1.45f)
        app.msime.android.theme.DesignRows.lineHeight(message2, 15f, 1.45f)
    }

    override fun onStart() {
        super.onStart()
        watching = hints.observeSwipeHint(::showHint)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        if (setupState() != shown) refresh()
        if (shown == SetupState.READY) tryOut()
        if (awaitingEnable) {
            awaitingEnable = false
            if (shown == SetupState.NOT_CURRENT) pickKeyboard()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_AWAITING_ENABLE, awaitingEnable)
        outState.putBoolean(STATE_GREETED, greeted)
    }

    override fun onPause() {
        notices.removeCallbacks(lookAgain)
        super.onPause()
    }

    override fun onStop() {
        watching?.close()
        watching = null
        super.onStop()
    }

    private fun advanceSetup() {
        if (setupState() == SetupState.NOT_ENABLED) {
            awaitingEnable = true
            openKeyboardList()
        } else {
            pickKeyboard()
        }
    }

    private fun refresh() {
        val state = setupState()
        shown = state
        val ready = state == SetupState.READY
        findViewById<View>(R.id.toolbar).visibility = if (ready) View.VISIBLE else View.GONE
        findViewById<View>(R.id.setup_page).visibility = if (ready) View.GONE else View.VISIBLE
        findViewById<View>(R.id.ready_page).visibility = if (ready) View.VISIBLE else View.GONE
        findViewById<Button>(R.id.setup_button).setText(
            if (state == SetupState.NOT_ENABLED) R.string.home_enable else R.string.setup_switch
        )
        val colors = Design.colors(this)
        if (ready) toolbarVisibility(colors)
        val page = if (ready) colors.surface else colors.bg
        findViewById<View>(R.id.home_root).setBackgroundColor(page)
        window.statusBarColor = page
        window.navigationBarColor = page
        notices.removeCallbacks(lookAgain)
        notices.removeAllViews()
        if (ready) ReleasedNoticeCard(this, lookAgain).addTo(notices)
        legacy.removeAllViews()
        setupLegacy.removeAllViews()
        SingleEditionGuide(this, ::refresh).addTo(if (ready) legacy else setupLegacy)
        showHint()
        display.apply(findViewById(android.R.id.content))
    }

    private fun showHint() {
        findViewById<View>(R.id.swipe_hint).visibility = if (hints.showsSwipeHint()) View.VISIBLE else View.GONE
    }

    private fun toolbarVisibility(colors: app.msime.android.theme.DesignColors) {
        findViewById<View>(R.id.toolbar).setBackgroundColor(colors.surface)
        findViewById<View>(R.id.ready_page).setBackgroundColor(colors.surface)
    }

    private fun tryOut() {
        if (greeted) return
        greeted = true
        val field = findViewById<EditText>(R.id.test_input)
        field.requestFocus()
        field.post {
            getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
    }
}

internal class LightAvatar(context: Context, colors: DesignColors) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val plate = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.WHITE)
        setStroke(density.roundToInt(), colors.outlineVariant)
    }
    private val logo = ContextCompat.getDrawable(context, R.drawable.ic_design_logo)?.mutate()
    internal val plateColor: Int get() = plate.color?.defaultColor ?: 0

    override fun draw(canvas: Canvas) {
        val rect = bounds
        plate.setBounds(rect)
        plate.draw(canvas)
        val mark = logo ?: return
        val height = (22f * density).roundToInt()
        val width = (height * 896f / 1266f).roundToInt()
        val cx = rect.exactCenterX()
        val cy = rect.exactCenterY()
        mark.setBounds(
            (cx - width / 2f).roundToInt(),
            (cy - height / 2f).roundToInt(),
            (cx + width / 2f).roundToInt(),
            (cy + height / 2f).roundToInt()
        )
        mark.draw(canvas)
    }

    override fun getIntrinsicWidth(): Int = (36f * density).roundToInt()

    override fun getIntrinsicHeight(): Int = (36f * density).roundToInt()

    override fun setAlpha(alpha: Int) {
        plate.alpha = alpha
        logo?.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        plate.colorFilter = colorFilter
        logo?.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
