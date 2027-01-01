/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.annotation.SuppressLint
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowCompat
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import kotlin.math.roundToInt

private const val WIDTH_DP = 300f
private const val EDGE_DP = 24f
private const val RADIUS_DP = 28f
private const val ROW_DP = 64f
private const val MOST_ROWS = 4
private const val ROUND_DP = 20f
private const val ICON_DP = 32f
private const val HEADROOM_DP = 48f
private const val CHECK_DP = 20f
private const val DIM = 0.32f
private const val LEAST_CONTRAST = 4.5
private const val RIPPLE_ALPHA = 0x1F

class KeyboardPicker(
    private val context: Context,
    private val switchTo: (String) -> Unit,
    private val token: () -> IBinder?
) {
    private var dialog: Dialog? = null

    fun show() {
        dismiss()
        val owner = token() ?: return
        dialog = Dialog(context).also {
            it.requestWindowFeature(Window.FEATURE_NO_TITLE)
            it.setContentView(centred(card()))
            it.window?.let { window -> place(window, owner) }
            it.show()
        }
    }

    fun dismiss(): Boolean {
        val open = dialog?.isShowing == true
        dialog?.dismiss()
        dialog = null
        return open
    }

    private fun place(window: Window, owner: IBinder) {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.addFlags(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        )
        window.attributes = window.attributes.also {
            it.token = owner
            it.type = WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG
            it.width = MATCH_PARENT
            it.height = MATCH_PARENT
            it.dimAmount = DIM
            it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                it.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                it.fitInsetsTypes = 0
            }
        }
    }

    private fun centred(card: View): View = FrameLayout(context).apply {
        val width = minOf(dp(WIDTH_DP), context.resources.displayMetrics.widthPixels - 2 * dp(EDGE_DP))
        addView(card, FrameLayout.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER))
        setPadding(0, dp(HEADROOM_DP), 0, dp(HEADROOM_DP))
        setOnClickListener { dismiss() }
    }

    private fun card(): View {
        val palette = ThemeManager.keyboardPalette(context)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(24f), dp(12f), dp(12f))
            background = round(palette.popupBackground, RADIUS_DP)
            clipToOutline = true
            isClickable = true
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val title = text(R.string.keyboard_picker_title, 16f, palette.popupText, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(18f))
            isAccessibilityHeading = true
        }
        card.addView(title, MATCH_PARENT, WRAP_CONTENT)
        val manager = context.getSystemService(InputMethodManager::class.java)
        for (method in manager?.enabledInputMethodList.orEmpty()) {
            val own = method.packageName == context.packageName
            val row = row(palette, method, chosen = own)
            row.setOnClickListener {
                dismiss()
                if (!own) leaveFor(method.id)
            }
            list.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { it.bottomMargin = dp(4f) })
        }
        card.addView(FewRows(context, list), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
        val manage = text(R.string.keyboard_picker_manage, 13f, linkColour(palette), bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(44f)
            setPadding(dp(16f), 0, dp(16f), 0)
            background = touched(null, palette.popupText)
            setOnClickListener {
                dismiss()
                val settings = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(settings)
            }
        }
        val foot = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
        card.addView(manage, foot.also { it.gravity = Gravity.END })
        return card
    }

    @SuppressLint("ViewConstructor")
    private class FewRows(context: Context, private val rows: LinearLayout) : ScrollView(context) {
        init {
            addView(rows)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            val most = (0 until minOf(MOST_ROWS, rows.childCount)).map(rows::getChildAt).sumOf {
                it.measuredHeight + (it.layoutParams as MarginLayoutParams).bottomMargin
            }
            if (measuredHeight > most) setMeasuredDimension(measuredWidth, most)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (!changed) return
            val chosen = (0 until rows.childCount).map(rows::getChildAt).firstOrNull { it.isSelected } ?: return
            if (chosen.bottom > height) scrollTo(0, chosen.bottom - height)
        }
    }

    private fun leaveFor(id: String) {
        try {
            switchTo(id)
        } catch (_: IllegalArgumentException) {
            context.getSystemService(InputMethodManager::class.java)?.showInputMethodPicker()
        }
    }

    private fun row(palette: ThemeManager.Palette, method: InputMethodInfo, chosen: Boolean): View {
        val ink = if (chosen) palette.activeForeground else palette.popupText
        val label = method.loadLabel(context.packageManager).toString()
        val icon = ImageView(context).apply { setImageDrawable(method.loadIcon(context.packageManager)) }
        val name = text(label, 16f, ink).apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val check = ImageView(context).apply {
            setImageResource(R.drawable.ic_design_check)
            setColorFilter(ink)
            visibility = if (chosen) View.VISIBLE else View.INVISIBLE
        }
        return LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(ROW_DP)
            setPadding(dp(14f), dp(8f), dp(14f), dp(8f))
            background = touched(if (chosen) palette.activeBackground else null, palette.popupText)
            isSelected = chosen
            contentDescription = label
            addView(icon, dp(ICON_DP), dp(ICON_DP))
            addView(
                name,
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).also {
                    it.marginStart = dp(14f)
                    it.marginEnd = dp(10f)
                }
            )
            addView(check, dp(CHECK_DP), dp(CHECK_DP))
        }
    }

    private fun linkColour(palette: ThemeManager.Palette): Int {
        val accent = ThemeManager.palette(context).primary
        val ground = ColorUtils.setAlphaComponent(palette.popupBackground, 0xFF)
        return if (ColorUtils.calculateContrast(accent, ground) >= LEAST_CONTRAST) accent else palette.popupText
    }

    private fun text(words: Int, size: Float, ink: Int, bold: Boolean = false) =
        text(context.getString(words), size, ink, bold)

    private fun text(words: String, size: Float, ink: Int, bold: Boolean = false) = TextView(context).apply {
        text = words
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        setTextColor(ink)
        typeface = ThemeManager.keyboardTypeface(context, bold) ?: if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        includeFontPadding = false
    }

    private fun touched(fill: Int?, ink: Int) = RippleDrawable(
        ColorStateList.valueOf(ColorUtils.setAlphaComponent(ink, RIPPLE_ALPHA)),
        fill?.let { round(it, ROUND_DP) },
        round(Color.WHITE, ROUND_DP)
    )

    private fun round(fill: Int, radius: Float) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Float): Int = (value * context.resources.displayMetrics.density).roundToInt()
}
