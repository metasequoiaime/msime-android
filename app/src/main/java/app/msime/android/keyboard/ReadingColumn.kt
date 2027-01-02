/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import kotlin.math.ceil
import kotlin.math.floor

class ReadingColumn @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    ScrollView(context, attrs) {
    class Item(val label: String, val description: String, val shrinks: Boolean = false)

    private val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var shown: List<String> = emptyList()
    fun blank(blank: Boolean) {
        list.animate().alpha(if (blank) 0f else 1f).setDuration(BLANK_MILLIS)
    }

    var onPick: (Int) -> Unit = {}
    var secretField = false
    var cornerRadiusPx = 0f
        set(value) {
            if (field == value) return
            field = value
            refreshColors()
        }

    private val speech = object : AccessibilityDelegate() {
        private val withheld get() = withheldFromSpeech(context, secretField)

        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (!withheld) return
            info.text = context.getString(R.string.key_spoken_hidden)
            info.contentDescription = info.text
        }

        override fun onInitializeAccessibilityEvent(host: View, event: AccessibilityEvent) {
            super.onInitializeAccessibilityEvent(host, event)
            if (!withheld) return
            event.text.clear()
            event.contentDescription = context.getString(R.string.key_spoken_hidden)
        }

        override fun dispatchPopulateAccessibilityEvent(host: View, event: AccessibilityEvent): Boolean =
            withheld || super.dispatchPopulateAccessibilityEvent(host, event)
    }
    private var itemHeight = usualItemHeight()

    init {
        isVerticalScrollBarEnabled = false
        addView(list, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        refreshColors()
    }

    fun show(items: List<Item>) {
        val labels = items.map(Item::label)
        if (labels == shown) return
        shown = labels
        list.removeAllViews()
        items.forEachIndexed { index, item ->
            val view = InkCentredText(context)
            view.text = item.label
            view.contentDescription = item.description
            view.accessibilityDelegate = speech
            view.gravity = Gravity.CENTER
            view.textSize = TEXT_SP
            if (item.shrinks) shrinkToFit(view)
            view.typeface = ThemeManager.keyboardTypeface(context, false)
            view.isClickable = true
            view.isFocusable = true
            view.setOnClickListener { onPick(index) }
            list.addView(view, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, itemHeight))
        }
        applyTextColor()
        scrollTo(0, 0)
    }

    private fun shrinkToFit(view: TextView) {
        view.maxLines = 1
        view.setAutoSizeTextTypeUniformWithConfiguration(
            SMALLEST_TEXT_SP,
            TEXT_SP.toInt(),
            1,
            TypedValue.COMPLEX_UNIT_SP
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        fitItems(MeasureSpec.getSize(heightMeasureSpec))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun fitItems(columnHeight: Int) {
        val usual = usualItemHeight()
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        itemHeight = if (columnHeight > 0 && list.childCount * usual > columnHeight) {
            val fitting = columnHeight.toFloat() / usual
            val whole = maxOf(1, (if (landscape) ceil(fitting) else floor(fitting + NEARLY_WHOLE)).toInt())
            columnHeight / whole
        } else {
            usual
        }
        for (i in 0 until list.childCount) {
            val item = list.getChildAt(i)
            if (item.layoutParams.height != itemHeight) {
                item.layoutParams = item.layoutParams.apply { height = itemHeight }
            }
        }
    }

    private fun usualItemHeight() = Math.round(ITEM_HEIGHT_DP * resources.displayMetrics.density)

    fun refreshColors() {
        val palette = ThemeManager.keyboardPalette(context)
        val design = ThemeManager.keyboardSkin(context)
        background = GradientDrawable().apply {
            if (design == null) {
                setColor(FunctionFace.of(palette.altKeyBackground, palette))
                cornerRadius = cornerRadiusPx
            } else {
                setColor(ColorUtils.setAlphaComponent(palette.keyBackground, TRACK_ALPHA))
                cornerRadius = design.cornerRadius.toFloat() * resources.displayMetrics.density
            }
        }
        clipToOutline = true
        applyTextColor()
    }

    private fun applyTextColor() {
        val color = ThemeManager.keyboardPalette(context).keyText
        for (i in 0 until list.childCount) (list.getChildAt(i) as TextView).setTextColor(color)
    }

    private companion object {
        const val BLANK_MILLIS = 120L
        const val ITEM_HEIGHT_DP = 44f
        const val TEXT_SP = 17f
        const val SMALLEST_TEXT_SP = 8
        const val TRACK_ALPHA = 0x80
        const val NEARLY_WHOLE = 0.1f
    }
}

private class InkCentredText(context: Context) : AppCompatTextView(context) {
    override fun onDraw(canvas: Canvas) {
        val shown = text.toString()
        if (!InkCentred.applies(shown)) return super.onDraw(canvas)
        paint.color = currentTextColor
        val at = InkCentred.place(paint, shown, width / 2f, height / 2f)
        canvas.drawText(shown, at.x, at.y, paint)
    }
}
