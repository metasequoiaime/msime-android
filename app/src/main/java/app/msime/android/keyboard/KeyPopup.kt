/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 *
 * Adapted from fcitx5-android input/popup/PopupComponent.kt,
 * PopupEntryUi.kt, PopupKeyboardUi.kt, PopupMenuUi.kt and PopupPreset.kt.
 * Rewritten in Java as a lightweight overlay hosted inside the IME window.
 */
package app.msime.android.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.msime.android.R
import app.msime.android.panels.PopupLayer
import app.msime.android.skin.SkinDesign
import app.msime.android.skin.opaque
import app.msime.android.theme.ThemeManager
import kotlin.math.abs

class KeyPopup(private val overlay: PopupLayer) {
    class MenuItem(@JvmField val label: String, @JvmField val action: () -> Unit)

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var regular: Typeface? = null
    private var cornerDp = 0
    private var medium: Typeface? = null

    private var colorPopupBg = 0
    private var colorPopupText = 0
    private var colorActiveBg = 0
    private var colorActiveFg = 0
    private var colorDivider = 0
    private var skin: SkinDesign? = null

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
    }

    private var previewView: PreviewView? = null
    private val fadePreview = Runnable { fadePreview() }
    private var previewShownAt = 0L
    private var previewFades = false
    private var altView: AltKeyboardView? = null

    private var altItems: Array<String>? = null
    private var altFocused = -1

    init {
        overlay.isClickable = false
        overlay.isFocusable = false
        refreshColors()
    }

    fun refreshColors() {
        val ctx = overlay.context
        val pal = ThemeManager.keyboardPalette(ctx)
        colorPopupBg = pal.popupBackground
        colorPopupText = pal.popupText
        colorActiveBg = pal.activeBackground
        colorActiveFg = pal.activeForeground
        colorDivider = pal.divider
        skin = ThemeManager.keyboardSkin(ctx)
        bgPaint.color = colorPopupBg
        textPaint.color = colorPopupText
        cornerDp = ThemeManager.keyRadiusDp(ctx)
        regular = ThemeManager.keyboardTypeface(ctx, false)
        medium = ThemeManager.keyboardTypeface(ctx, true)
        if (regular != null) {
            textPaint.typeface = regular
        }
        dismissPreview()
        dismissAlt()
    }

    private fun keyCorner(context: Context): Float = dp(context, cornerDp.toFloat()).toFloat()

    fun showPreview(keyRectInOverlay: RectF, main: String) {
        dismissAlt()
        settlePreview()
        val ctx = overlay.context
        val preview = previewView ?: PreviewView(ctx).also {
            previewView = it
            overlay.addView(it)
        }
        preview.setContent(main)
        val overlayW = if (overlay.width > 0) overlay.width else 1080
        val aroundKey = Math.round(keyRectInOverlay.width()) + dp(ctx, PREVIEW_WIDER_DP)
        val width = maxOf(dp(ctx, PREVIEW_MIN_WIDTH_DP), aroundKey)
        val gap = dp(ctx, 2f)
        val bottom = Math.round(keyRectInOverlay.top) - gap
        val least = Math.round(keyRectInOverlay.height())
        val height = bottom.coerceIn(least, maxOf(least, dp(ctx, PREVIEW_HEIGHT_DP)))
        var left = Math.round(keyRectInOverlay.centerX() - width / 2f)
        left = maxOf(gap, minOf(overlayW - width - gap, left))
        val lp = FrameLayout.LayoutParams(width, height)
        lp.leftMargin = left
        lp.topMargin = maxOf(0, bottom - height)
        preview.layoutParams = lp
        preview.visibility = View.VISIBLE
        previewShownAt = SystemClock.uptimeMillis()
        preview.invalidate()
    }

    val isPreviewShowing: Boolean get() = previewView?.visibility == View.VISIBLE

    fun slidePreview(symbol: String, progress: Float, direction: Int) {
        if (isPreviewShowing) previewView?.slide(symbol, progress, direction)
    }

    fun releasePreview() {
        val preview = previewView ?: return
        if (!isPreviewShowing || previewFades) return
        preview.removeCallbacks(fadePreview)
        val left = previewShownAt + PREVIEW_LEAST_MS - SystemClock.uptimeMillis()
        if (left > 0) preview.postDelayed(fadePreview, left) else fadePreview()
    }

    private fun fadePreview() {
        previewFades = true
        previewView?.animate()?.alpha(0f)?.setDuration(PREVIEW_FADE_MS)?.withEndAction(::dismissPreview)
    }

    private fun settlePreview() {
        val preview = previewView ?: return
        preview.removeCallbacks(fadePreview)
        preview.animate().cancel()
        preview.alpha = 1f
        previewFades = false
    }

    fun dismissPreview() {
        settlePreview()
        previewView?.visibility = View.GONE
    }

    private val clearHint = SlideHint()
    private val undoHint = SlideHint()

    private var cancelling = false

    private val slideVisible: Boolean get() = clearHint.visible || undoHint.visible

    val isClearShowing: Boolean
        get() = slideVisible && !cancelling

    val isCancelShowing: Boolean
        get() = slideVisible && cancelling

    fun showSlide(keyRectInOverlay: RectF, clear: Boolean, undo: Boolean) {
        val ctx = overlay.context
        cancelling = false
        clearHint.line = if (clear) ctx.getString(R.string.clear_by_sliding) else null
        undoHint.line = if (undo) ctx.getString(R.string.undo_by_sliding) else null
        clearHint.place(keyRectInOverlay, widthOfKeys = 2)
        undoHint.place(keyRectInOverlay, widthOfKeys = 2, below = true)
        armSlide(clear = false, undo = false)
    }

    fun showCancel(anchorInOverlay: RectF) {
        cancelling = true
        clearHint.line = "$UP_ARROW ${overlay.context.getString(R.string.voice_cancel)}"
        undoHint.line = null
        clearHint.place(anchorInOverlay, widthOfKeys = 0)
        armSlide(clear = false, undo = false)
    }

    fun armSlide(clear: Boolean, undo: Boolean) {
        clearHint.paint(armed = clear, hidden = undo, fill = CLEAR_ARMED_COLOR, ink = Color.WHITE)
        undoHint.paint(armed = undo, hidden = clear, fill = colorActiveBg, ink = colorActiveFg)
    }

    fun dismissClear() {
        clearHint.hide()
        undoHint.hide()
    }

    private inner class SlideHint {
        private var box: TextView? = null
        var line: String? = null

        val visible: Boolean get() = box?.visibility == View.VISIBLE

        fun hide() {
            box?.visibility = View.GONE
        }

        fun place(key: RectF, widthOfKeys: Int, below: Boolean = false) {
            val text = line ?: return
            val ctx = overlay.context
            val view = box ?: TextView(ctx).also {
                box = it
                it.gravity = Gravity.CENTER
                it.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                it.elevation = dp(ctx, 4f).toFloat()
                overlay.addView(it)
            }
            view.typeface = medium ?: Typeface.DEFAULT_BOLD
            view.text = text
            val gap = dp(ctx, 4f)
            val screen = ctx.resources.displayMetrics
            val overlayW = if (overlay.width > 0) overlay.width else screen.widthPixels
            val overlayH = if (overlay.height > 0) overlay.height else screen.heightPixels
            val widest = Math.round(view.paint.measureText(text)) + dp(ctx, 24f)
            val width = maxOf(dp(ctx, CLEAR_WIDTH_DP), Math.round(key.width() * widthOfKeys), widest)
                .coerceAtMost(overlayW - gap * 2)
            val height = maxOf(dp(ctx, CLEAR_HEIGHT_DP), view.lineHeight + dp(ctx, 12f))
            val above = Math.round(key.top) - height - gap
            val under = Math.round(key.bottom) + gap
            val beside = if (below) under + height > overlayH else cancelling && above < 0
            val wanted = when {
                !beside -> key.centerX() - width / 2f
                below -> key.left - gap - width
                else -> key.centerX() - dp(ctx, FINGER_REACH_DP) - width
            }
            val top = when {
                beside -> Math.round(key.centerY() - height / 2f)
                below -> under
                else -> above
            }
            view.layoutParams = FrameLayout.LayoutParams(width, height).also {
                it.leftMargin = Math.round(wanted).coerceIn(gap, maxOf(gap, overlayW - width - gap))
                it.topMargin = maxOf(0, top)
            }
        }

        fun paint(armed: Boolean, hidden: Boolean, fill: Int, ink: Int) {
            val view = box ?: return
            view.visibility = if (line == null || hidden) View.GONE else View.VISIBLE
            view.background = GradientDrawable().also {
                it.setColor(if (armed) fill else colorPopupBg)
                it.cornerRadius = keyCorner(view.context)
            }
            view.setTextColor(if (armed) ink else colorPopupText)
        }
    }

    fun showAltKeyboard(
        keyRectInOverlay: RectF,
        items: Array<String>?,
        ranked: Boolean = false,
        icons: List<Int> = emptyList()
    ) {
        dismissPreview()
        if (items == null || items.isEmpty()) return
        dismissAlt()
        val ctx = overlay.context
        val count = minOf(items.size, 12)
        val shown = items.copyOfRange(0, count)
        altItems = shown
        altFocused = if (icons.isEmpty()) 0 else count / 2
        val view = altView ?: AltKeyboardView(ctx).also {
            altView = it
            overlay.addView(it)
        }
        view.setItems(shown, keyRectInOverlay, ranked, icons)
        view.setFocused(altFocused)
        view.visibility = View.VISIBLE
        view.invalidate()
    }

    fun dismissAlt() {
        altFocused = -1
        altItems = null
        altView?.visibility = View.GONE
    }

    val isAltShowing: Boolean
        get() = altView?.visibility == View.VISIBLE

    fun onMove(overlayX: Float, overlayY: Float): Boolean {
        val view = altView
        if (view == null || !isAltShowing || altItems == null) return true
        val index = view.hitTest(overlayX, overlayY)
        if (index == OUTSIDE_CANCEL) {
            if (altFocused != -1) {
                altFocused = -1
                view.setFocused(-1)
            }
            return false
        }
        if (index >= 0 && index != altFocused) {
            altFocused = index
            view.setFocused(index)
        }
        return true
    }

    fun commitAlt(): String? {
        var result: String? = null
        val items = altItems
        if (altFocused >= 0 && items != null && altFocused < items.size) {
            result = items[altFocused]
        }
        dismissAlt()
        return result
    }

    fun toOverlayX(rawX: Float): Float {
        val loc = IntArray(2)
        overlay.getLocationOnScreen(loc)
        return rawX - loc[0]
    }

    fun toOverlayY(rawY: Float): Float {
        val loc = IntArray(2)
        overlay.getLocationOnScreen(loc)
        return rawY - loc[1]
    }

    fun showMenu(anchor: View, items: List<MenuItem>?, columns: Int = 1) {
        if (items.isNullOrEmpty()) return
        val loc = IntArray(2)
        anchor.getLocationOnScreen(loc)
        showMenuAt(loc[0] + anchor.width / 2, loc[1], items, columns)
    }

    fun showMenuAt(screenX: Int, screenY: Int, items: List<MenuItem>?, columns: Int = 1) {
        openMenu(items, columns) { menuW, menuH, width, height ->
            val anchorX = Math.round(toOverlayX(screenX.toFloat()))
            val anchorY = Math.round(toOverlayY(screenY.toFloat()))
            val gap = dp(overlay.context, 8f)
            val above = anchorY - menuH - gap
            val y = if (above < 0) minOf(height - menuH, anchorY + gap) else above
            Point(minOf(width - menuW, anchorX - menuW / 2), y)
        }
    }

    fun showMenuAtCorner(keyOnScreen: RectF, items: List<MenuItem>) {
        openMenu(items, 1, compact = true) { menuW, menuH, width, _ ->
            val right = Math.round(toOverlayX(keyOnScreen.right))
            val left = Math.round(toOverlayX(keyOnScreen.left))
            val fits = right + menuW <= width
            Point(if (fits) right else left - menuW, Math.round(toOverlayY(keyOnScreen.top)) - menuH)
        }
    }

    private fun openMenu(
        items: List<MenuItem>?,
        columns: Int,
        compact: Boolean = false,
        place: (Int, Int, Int, Int) -> Point
    ) {
        if (items.isNullOrEmpty()) return
        dismissPreview()
        dismissMenu()
        menuShown++
        val ctx = overlay.context
        val list: ViewGroup = if (columns > 1) {
            GridLayout(ctx).apply { columnCount = columns }
        } else {
            LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        }
        val bg = GradientDrawable()
        bg.setColor(colorPopupBg)
        bg.cornerRadius = keyCorner(ctx)
        val padV = dp(ctx, 4f)
        list.setPadding(dp(ctx, 4f), padV, dp(ctx, 4f), padV)
        for (item in items) {
            val width = when {
                compact -> COMPACT_MENU_WIDTH_DP
                columns > 1 -> 44f
                else -> 132f
            }
            val entry = menuEntry(ctx, item, dp(ctx, width))
            if (compact) {
                entry.includeFontPadding = false
                entry.minHeight = dp(ctx, COMPACT_MENU_ROW_DP)
                entry.setPadding(entry.paddingLeft, 0, entry.paddingRight, 0)
            }
            list.addView(entry)
        }
        val scroll = ScrollView(ctx)
        scroll.elevation = dp(ctx, 4f).toFloat()
        scroll.background = bg
        scroll.addView(list)
        val width = if (overlay.width > 0) overlay.width else ctx.resources.displayMetrics.widthPixels
        val height = if (overlay.height > 0) overlay.height else ctx.resources.displayMetrics.heightPixels
        scroll.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val menuW = scroll.measuredWidth
        val menuH = minOf(scroll.measuredHeight, height)
        val spot = place(menuW, menuH, width, height)
        overlay.openMenu(scroll, maxOf(0, spot.x), maxOf(0, spot.y), menuH)
    }

    private fun menuEntry(ctx: Context, item: MenuItem, minimumWidth: Int): TextView {
        val tv = menuText(ctx, item.label)
        tv.minWidth = minimumWidth
        val ripple = TypedValue()
        if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            tv.setBackgroundResource(ripple.resourceId)
        }
        tv.setOnClickListener {
            dismissMenu()
            item.action()
        }
        return tv
    }

    private fun menuText(ctx: Context, label: String): TextView {
        val tv = TextView(ctx)
        tv.text = label
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        tv.setTextColor(colorPopupText)
        tv.typeface = regular ?: Typeface.DEFAULT
        tv.gravity = Gravity.CENTER_VERTICAL
        tv.setPadding(dp(ctx, 16f), dp(ctx, 10f), dp(ctx, 16f), dp(ctx, 10f))
        return tv
    }

    var menuShown = 0
        private set

    val isMenuShowing: Boolean
        get() = overlay.isMenuOpen

    fun dismissMenu(): Boolean = overlay.closeMenu()

    fun dismissAll() {
        dismissClear()
        dismissPreview()
        dismissAlt()
        dismissMenu()
    }

    private fun dp(ctx: Context, value: Float): Int = Math.round(value * ctx.resources.displayMetrics.density)

    @Suppress("DEPRECATION")
    private fun sp(ctx: Context, value: Float): Float = value * ctx.resources.displayMetrics.scaledDensity

    private fun outline(canvas: Canvas, box: RectF, corner: Float, color: Int) {
        ringPaint.color = color
        canvas.drawRoundRect(box, corner, corner, ringPaint)
    }

    private inner class PreviewView(context: Context) : View(context) {
        private var main = ""

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
            elevation = dp(context, 4f).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, keyCorner(context))
            }
        }

        private val slideFace = SlideFace()
        private val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var symbol = ""
        private var progress = 0f
        private var direction = 1

        fun setContent(main: String) {
            this.main = main
            progress = 0f
            invalidateOutline()
        }

        fun slide(symbol: String, progress: Float, direction: Int) {
            if (this.symbol == symbol && this.progress == progress) return
            this.symbol = symbol
            this.progress = progress
            this.direction = direction
            invalidate()
        }

        private fun drawSlide(canvas: Canvas, baseline: Float) {
            val face = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val letter = slideFace.centreOf(main, face.centerX(), baseline, textPaint)
            smallPaint.set(textPaint)
            smallPaint.textSize = textPaint.textSize * SLIDE_FROM_SCALE
            val start = PointF(face.centerX(), face.centerY() - direction * face.height() * SLIDE_FROM_SHARE)
            slideFace.drawLetter(canvas, SlideGlyph(main, textPaint, letter), face, progress, direction)
            slideFace.drawSymbol(canvas, SlideGlyph(symbol, smallPaint, start), face, progress, textPaint, false)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val radius = keyCorner(context)
            bgPaint.color = colorPopupBg
            canvas.drawRoundRect(RectF(0f, 0f, w, h), radius, radius, bgPaint)
            if (skin != null) outline(canvas, RectF(0f, 0f, w, h), radius, RING_COLOR)
            textPaint.color = colorPopupText
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = regular ?: Typeface.DEFAULT
            textPaint.textSize = minOf(dp(context, PREVIEW_TEXT_DP).toFloat(), h * 0.62f)
            val fm = textPaint.fontMetrics
            val cy = h / 2f - (fm.ascent + fm.descent) / 2f
            if (progress > 0f) {
                drawSlide(canvas, cy)
            } else if (InkCentred.applies(main)) {
                val at = InkCentred.place(textPaint, main, w / 2f, h / 2f)
                canvas.drawText(main, at.x, at.y, textPaint)
            } else {
                canvas.drawText(main, w / 2f, cy, textPaint)
            }
        }
    }

    private inner class AltKeyboardView(context: Context) : View(context) {
        private var items = emptyArray<String>()
        private var icons = emptyList<Drawable>()
        private var columns = 1
        private var rows = 1
        private var cellW = 0
        private var cellH = 0
        private val container = RectF()
        private val cells = ArrayList<RectF>()
        private var focused = 0
        private val triggerRect = RectF()

        init {
            setLayerType(LAYER_TYPE_SOFTWARE, null)
        }

        private val onRightHalf: Boolean
            get() = triggerRect.centerX() * 2 > this@KeyPopup.overlay.width

        private fun outwardFrom(under: Int): List<Int> {
            val inward = if (onRightHalf) -1 else 1
            return (0 until columns).sortedWith(
                compareBy({ abs(it - under) }, { if ((it - under) * inward > 0) 0 else 1 })
            )
        }

        private fun readingFrom(under: Int): List<Int> = if (onRightHalf) {
            (under downTo 0) + (under + 1 until columns)
        } else {
            (under until columns) + (under - 1 downTo 0)
        }

        private fun cellsInOrder(): List<Int> = (0 until columns).toList()

        fun setItems(items: Array<String>, trigger: RectF, ranked: Boolean, icons: List<Int>) {
            this.items = items
            this.icons = icons.mapNotNull { context.getDrawable(it)?.mutate() }
            triggerRect.set(trigger)
            val count = items.size
            val pad = dp(context, 4f)
            val host = this@KeyPopup.overlay
            val overlayW = if (host.width > 0) host.width else 1080
            val room = overlayW - pad * 4
            val widest = maxOf(1, room / dp(context, ALT_MIN_CELL_DP))
            rows = (count + widest - 1) / widest
            columns = (count + rows - 1) / rows
            cellW = minOf(dp(context, if (icons.isEmpty()) ALT_CELL_DP else TOOL_CELL_DP), room / columns)
            cellH = dp(context, ALT_CELL_DP)
            val popupW = columns * cellW + pad * 2
            val popupH = rows * cellH + pad * 2
            val cx = trigger.centerX()
            val rightHalf = cx * 2 > overlayW
            val preferred = when {
                icons.isNotEmpty() -> columns / 2
                rightHalf -> columns - 1
                else -> 0
            }
            var left = Math.round(cx - cellW * (preferred + 0.5f)) - pad
            left = maxOf(pad, minOf(overlayW - popupW - pad, left))
            val top = maxOf(0, Math.round(trigger.top) - popupH - pad)
            container.set(left.toFloat(), top.toFloat(), (left + popupW).toFloat(), (top + popupH).toFloat())
            val under = ((cx - left - pad) / cellW).toInt().coerceIn(0, columns - 1)
            val order = when {
                icons.isNotEmpty() -> cellsInOrder()
                ranked -> outwardFrom(under)
                else -> readingFrom(under)
            }
            cells.clear()
            for (idx in 0 until count) {
                val l = container.left + pad + order[idx % columns] * cellW
                val t = container.top + pad + (rows - 1 - idx / columns) * cellH
                cells.add(RectF(l, t, l + cellW, t + cellH))
            }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun setFocused(index: Int) {
            focused = index
            invalidate()
        }

        fun hitTest(x: Float, y: Float): Int {
            val margin = dp(context, 24f).toFloat()
            if (x < container.left - margin || x > container.right + margin ||
                y < container.top - margin || y > maxOf(container.bottom, triggerRect.bottom) + margin
            ) {
                return OUTSIDE_CANCEL
            }
            val row = y.coerceIn(container.top, container.bottom)
            return cells.indices.minBy { index ->
                val cell = cells[index]
                val dx = maxOf(cell.left - x, x - cell.right, 0f)
                val dy = maxOf(cell.top - row, row - cell.bottom, 0f)
                dx * dx + dy * dy
            }
        }

        private fun drawIcon(canvas: Canvas, icon: Drawable, cell: RectF, color: Int) {
            val half = dp(context, TOOL_ICON_DP) / 2
            val x = Math.round(cell.centerX())
            val y = Math.round(cell.centerY())
            icon.setTint(color)
            icon.setBounds(x - half, y - half, x + half, y + half)
            icon.draw(canvas)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (items.isEmpty()) return
            val radius = keyCorner(context)
            val design = skin
            val corner = when {
                icons.isNotEmpty() -> container.height() / 2f
                design == null -> radius
                else -> dp(context, SKIN_BOX_RADIUS_DP).toFloat()
            }
            bgPaint.color = if (design == null) colorPopupBg else design.background.opaque()
            bgPaint.setShadowLayer(dp(context, 2f).toFloat(), 0f, dp(context, 1f).toFloat(), 0x40000000)
            canvas.drawRoundRect(container, corner, corner, bgPaint)
            bgPaint.clearShadowLayer()
            if (design != null) outline(canvas, container, corner, design.accent.opaque())
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = regular ?: Typeface.DEFAULT
            textPaint.textSize = sp(context, 20f)
            var i = 0
            while (i < cells.size && i < items.size) {
                val cell = cells[i]
                val active = i == focused
                if (active) {
                    bgPaint.color = colorActiveBg
                    if (icons.isEmpty()) {
                        canvas.drawRoundRect(cell, radius, radius, bgPaint)
                    } else {
                        canvas.drawCircle(cell.centerX(), cell.centerY(), cell.height() / 2f, bgPaint)
                    }
                }
                textPaint.color = if (active) colorActiveFg else colorPopupText
                val icon = icons.getOrNull(i)
                if (icon != null) {
                    drawIcon(canvas, icon, cell, textPaint.color)
                    i++
                    continue
                }
                val fm = textPaint.fontMetrics
                val at = if (InkCentred.applies(items[i])) {
                    InkCentred.place(textPaint, items[i], cell.centerX(), cell.centerY())
                } else {
                    PointF(cell.centerX(), cell.centerY() - (fm.ascent + fm.descent) / 2f)
                }
                canvas.drawText(items[i], at.x, at.y, textPaint)
                i++
            }
        }
    }

    private companion object {
        private const val PREVIEW_LEAST_MS = 120L
        private const val PREVIEW_FADE_MS = 80L
        private const val PREVIEW_WIDER_DP = 14f
        private const val SLIDE_FROM_SCALE = 0.45f
        private const val SLIDE_FROM_SHARE = 0.34f
        const val PREVIEW_MIN_WIDTH_DP = 50f
        const val PREVIEW_HEIGHT_DP = 54f
        const val PREVIEW_TEXT_DP = 30f
        const val ALT_MIN_CELL_DP = 32f
        const val ALT_CELL_DP = 42f
        const val TOOL_CELL_DP = 48f
        const val TOOL_ICON_DP = 22f
        const val COMPACT_MENU_WIDTH_DP = 112f
        const val COMPACT_MENU_ROW_DP = 40f
        const val CLEAR_WIDTH_DP = 112f
        const val CLEAR_HEIGHT_DP = 44f
        const val FINGER_REACH_DP = 24f
        const val UP_ARROW = "↑"
        const val CLEAR_ARMED_COLOR = 0xFFC62828.toInt()
        const val OUTSIDE_CANCEL = -2
        const val RING_COLOR = 0x14000000
        const val SKIN_BOX_RADIUS_DP = 10f
    }
}
