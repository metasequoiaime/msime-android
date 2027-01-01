/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2021-2024 Fcitx5 for Android Contributors
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 *
 * Candidate strip: label / text / comment layout and press highlight adapted
 * from fcitx5-android input/candidates/CandidateItemUi.kt and
 * HorizontalCandidateViewAdapter.kt.
 */
package app.msime.android.keyboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeProvider
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.input.InputFeedbacks
import app.msime.android.settings.SettingsStore
import app.msime.android.theme.Fonts
import app.msime.android.theme.ThemeManager
import kotlin.math.abs
import kotlin.math.min

class CandidateView : View {
    interface Listener {
        fun onCandidateSelected(indexInAll: Int)
        fun onCandidateLongPress(indexInAll: Int, text: String, rawX: Float, rawY: Float)
        fun onExpand()
    }

    private var colorText = 0
    private var colorLabel = 0
    private var colorComment = 0
    private var colorDivider = 0
    private var colorArrow = 0
    private var colorChosen = 0
    private var colorHighlight = 0
    private var colorBar = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val commentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barPaint = Paint()

    private var regularTypeface: Typeface = Typeface.DEFAULT
    private var mediumTypeface: Typeface = Typeface.DEFAULT_BOLD
    private var endIcon: Drawable? = null

    var candidates: List<MsimeEngine.Candidate> = ArrayList()
        private set
    var style = CandidateStyle()
        set(value) {
            field = value
            remeasure()
        }
    private var preedit = ""
    var highlighted = -1
        private set
    private var measured: CandidateRow? = null
    private var split: CandidatePages? = null
    private var unlaidFirst = 0
    private val scroll by lazy { CandidateScroll(this, ::furthestOffset, ::settled) }
    private var reported: IntRange = IntRange.EMPTY
    private val viewport: Float
        get() = width - dp(EXPAND_DP)
    private val row: CandidateRow
        get() = measured ?: CandidateRow(candidates.size, dp(START_INSET_DP), ::cellWidth).also { measured = it }
    private val anchor: Int
        get() = when {
            candidates.isEmpty() -> 0
            width == 0 -> unlaidFirst.coerceAtMost(candidates.lastIndex)
            else -> row.firstFrom(scroll.offset)
        }
    val pages: CandidatePages
        get() = split
            ?: CandidatePages(candidates.size, if (unnumberedFirst) 1 else 0) { start, _ -> lengthFrom(start) }
                .also { split = it }
    val page: Int
        get() = if (candidates.isEmpty()) 0 else pages.pageOf(anchor)
    val pageLength: Int
        get() = if (width == 0 || candidates.isEmpty()) DEFAULT_LENGTH else shownRange.count()
    private val shownRange: IntRange
        get() = pages.startOf(page) until pages.end(page)
    private val shownCandidates: List<MsimeEngine.Candidate>
        get() = candidates.subList(pages.startOf(page), pages.end(page))
    val shownLabels: List<String>
        get() = shownCandidates.map { it.label }
    private val markedSlot: Int
        get() = (highlighted - pages.startOf(page)).takeIf { highlighted >= 0 && it in shownCandidates.indices } ?: -1
    val shownHighlight: Int
        get() = when {
            markedSlot >= 0 -> markedSlot
            page == 0 && candidates.isNotEmpty() -> 0
            else -> -1
        }
    var comment: (MsimeEngine.Candidate) -> String = { it.annotation }
    var onPageChanged: () -> Unit = {}
    var unnumberedFirst = false
        set(value) {
            if (field == value) return
            field = value
            split = null
        }
    var numberByPage = false
        set(value) {
            if (field == value) return
            field = value
            remeasure()
        }
    var suggesting = false
        set(value) {
            field = value
            endIcon = ContextCompat.getDrawable(context, if (value) R.drawable.ic_close else EXPAND_ICON)
            remeasure()
        }
    private var listener: Listener? = null
    private var held: PressedCandidate? = null
    private val pressedIndex: Int
        get() = held?.indexIn(candidates.size) { candidates[it].text } ?: -1
    private var downX = 0f
    private var downRawX = 0f
    private var downRawY = 0f
    private var longPressFired = false
    private var stoppedCoasting = false

    private val spoken = SpokenNodes(this, ::spokenSlots)
    var secretField = false
        set(value) {
            field = value
            spoken.changed()
        }
    private val expandRect = RectF()
    private val slots = ArrayList<Pair<Int, RectF>>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val longPressRunnable = Runnable {
        val listener = listener
        val index = pressedIndex
        if (index >= 0 && listener != null) {
            longPressFired = true
            listener.onCandidateLongPress(index, candidates[index].text, downRawX, downRawY)
        }
    }

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init(context)
    }

    constructor(context: Context) : super(context) {
        init(context)
    }

    private fun init(context: Context) {
        readSettings(context)
        applyPalette(context)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        textPaint.textAlign = Paint.Align.CENTER
        labelPaint.textAlign = Paint.Align.LEFT
        commentPaint.textAlign = Paint.Align.CENTER
        dividerPaint.color = colorDivider
        loadFonts(context)
        endIcon = ContextCompat.getDrawable(context, EXPAND_ICON)
    }

    private var chosenLook: ChosenLook? = null

    private fun loadFonts(context: Context) {
        regularTypeface = Fonts.regular(context)
        mediumTypeface = Fonts.medium(context)
        textPaint.typeface = regularTypeface
        labelPaint.typeface = regularTypeface
        commentPaint.typeface = regularTypeface
    }

    private fun readSettings(context: Context) {
        val settings = SettingsStore(context)
    }

    fun label(slot: Int): String? {
        val index = pages.startOf(page) + slot
        return if (numberByPage) pages.numberOnPage(page, index)?.toString() else null
    }

    fun highlight(index: Int) {
        highlighted = index
        reveal(index)
        invalidate()
    }

    fun refreshColors() {
        readSettings(context)
        applyPalette(context)
        loadFonts(context)
        remeasure()
        spoken.changed()
    }

    private fun applyPalette(context: Context) {
        val pal = ThemeManager.keyboardPalette(context)
        colorText = pal.candidateText
        colorLabel = pal.candidateLabel
        colorComment = pal.candidateComment
        colorDivider = pal.divider
        colorArrow = pal.candidateText
        colorHighlight = pal.keyPressHighlight
        colorBar = pal.barColor
        colorChosen = chosenInk(pal)
        chosenLook = ChosenLook.of(context)
        dividerPaint.color = colorDivider
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setCandidates(preedit: String?, candidates: List<MsimeEngine.Candidate>?, unnumbered: Boolean = false) {
        unnumberedFirst = unnumbered
        this.preedit = preedit ?: ""
        if (candidates?.map { it.text } != this.candidates.map { it.text }) {
            highlighted = -1
            toStart()
            reported = IntRange.EMPTY
        }
        this.candidates = candidates ?: ArrayList()
        remeasure()
        spoken.changed()
    }

    private fun toStart() {
        unlaidFirst = 0
        scroll.jumpTo(0f)
    }

    fun resetPage() {
        toStart()
        split = null
        highlighted = -1
        spoken.changed()
        invalidate()
    }

    val browsing: Boolean
        get() = anchor > 0 || scroll.offset > 0f || scroll.dragging || held != null

    val pageCount: Int
        get() = maxOf(1, pages.count)

    private fun remeasure() {
        measured = null
        split = null
        invalidate()
    }

    private fun need(index: Int): Float {
        val padding = prepareText(index)
        return maxOf(textPaint.measureText(candidates[index].label) + padding, dp(MIN_CELL_DP))
    }

    private fun prepareText(index: Int): Float {
        val label = candidates[index].label
        textPaint.typeface = if (index == 0 && !suggesting) mediumTypeface else regularTypeface
        textPaint.textSize = minOf(sp(style.textSizeSp), height * MAX_TEXT_ROW_SHARE)
        val usual = dp(CandidateStyle().textSizeSp)
        val baseline = commentBaseline()
        val center = height / 2f - dp(COMMENT_LIFT_DP)
        textPaint.textSize = textPaint.sizeAboveReading(
            deepestReference(label),
            regularTypeface,
            center,
            commentPaint,
            baseline,
            dp(1f),
            usual
        )
        if (!numberByPage || abs(textPaint.textSize - usual) < 0.5f) return dp(CELL_PADDING_DP)
        labelPaint.textSize = resources.smallTextSize(9f)
        return 2 * (dp(4f) + labelPaint.measureText(WIDEST_NUMBER) + dp(1f))
    }

    private fun commentBottom(): Float =
        dp(COMMENT_BOTTOM_DP) + ((height - dp(ROW_DP)) * COMMENT_ROOM_SHARE).coerceIn(0f, dp(COMMENT_BOTTOM_DP))

    private fun commentBaseline(): Float {
        commentPaint.typeface = regularTypeface
        commentPaint.textSize = resources.smallTextSize(9f)
        return height - commentBottom() - commentPaint.fontMetrics.descent
    }

    private fun cellWidth(index: Int): Float = minOf(need(index), viewport - dp(START_INSET_DP))

    private fun lengthFrom(start: Int): Int {
        val length = if (width == 0) {
            minOf(DEFAULT_LENGTH, candidates.size - start)
        } else {
            val from = if (start == anchor) scroll.offset else row.aligned(start)
            row.fitting(start, from + viewport)
        }
        return if (start < anchor) minOf(length, anchor - start) else length
    }

    private fun furthestOffset(reach: Float): Float = row.maxOffset(viewport, reach)

    private fun reveal(index: Int) {
        if (index < 0) {
            toStart()
        } else {
            if (index >= candidates.size || index in shownRange) return
            moveTo(if (index < anchor || width == 0) pages.startOf(pages.pageOf(index)) else index)
        }
        split = null
    }

    fun visibleCandidates(): List<MsimeEngine.Candidate> = shownCandidates

    fun nextPage() {
        val next = pages.start(page + 1) ?: return
        turnTo(next)
    }

    fun prevPage() {
        if (page > 0) turnTo(pages.startOf(page - 1))
    }

    private fun moveTo(first: Int) {
        if (width == 0) unlaidFirst = first else scroll.jumpTo(row.aligned(first))
        split = null
    }

    private fun turnTo(first: Int) {
        moveTo(first)
        settled()
    }

    private fun settled() {
        split = null
        spoken.changed()
        invalidate()
        if (candidates.isEmpty()) return
        val shown = shownRange
        val before = if (reported.isEmpty()) 0 else reported.first
        reported = shown
        if (shown.first != before) onPageChanged()
    }

    private val wheel = WheelPaging()

    override fun computeScroll() {
        val before = scroll.offset
        scroll.advance()
        if (scroll.offset != before) split = null
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (!style.swipePaging || candidates.isEmpty() || !event.isWheelScroll) return super.onGenericMotionEvent(event)
        when (wheel.pagesFor(event)) {
            1 -> nextPage()
            -1 -> prevPage()
        }
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            Math.round(dp(ROW_DP))
        }
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        remeasure()
        if (oldw == 0 && unlaidFirst > 0) moveTo(unlaidFirst)
        if (highlighted >= 0) reveal(highlighted)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint(canvas)
        spoken.drawn()
    }

    private fun paint(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val right = viewport
        if (chosenLook != null && (candidates.isNotEmpty() || preedit.isNotEmpty())) {
            barPaint.color = colorBar
            canvas.drawRect(0f, 0f, right, h, barPaint)
            canvas.drawRect(right, 0f, right + maxOf(1f, dp(0.7f)), h, dividerPaint)
        }
        expandRect.set(right, 0f, w, h)
        slots.clear()
        val middle = h / 2f
        drawExpand(canvas, middle)
        if (candidates.isEmpty()) {
            textPaint.color = colorText
            textPaint.typeface = regularTypeface
            textPaint.textSize = sp(17f)
            val fm = textPaint.fontMetrics
            canvas.drawText(
                textPaint.keepingTail(preedit, right - dp(CELL_PADDING_DP)),
                right / 2f,
                middle - (fm.ascent + fm.descent) / 2f,
                textPaint
            )
            return
        }
        canvas.save()
        canvas.clipRect(0f, 0f, right, h)
        var index = 0
        while (index < candidates.size && row.left(index) - scroll.offset < right) {
            if (row.right(index) - scroll.offset > 0f) drawCell(canvas, index, middle)
            index++
        }
        canvas.restore()
    }

    private fun drawExpand(canvas: Canvas, middle: Float) {
        val icon = endIcon ?: return
        val half = dp(12f)
        val cx = width - dp(22f)
        icon.setTint(colorArrow)
        icon.setBounds(
            Math.round(cx - half),
            Math.round(middle - half),
            Math.round(cx + half),
            Math.round(middle + half)
        )
        icon.draw(canvas)
    }

    private fun drawCell(canvas: Canvas, index: Int, middle: Float) {
        val h = height.toFloat()
        val candidate = candidates[index]
        val left = row.left(index) - scroll.offset
        val right = row.right(index) - scroll.offset
        val slot = RectF(left, 0f, right, h)
        val cellWidth = right - left
        val reach = if (index == candidates.lastIndex && right < viewport) viewport else right
        slots.add(index to RectF(if (index == 0) 0f else left, 0f, reach, h))
        val chosen = !suggesting && index == pages.selected(highlighted)
        val note = if (cellWidth > dp(48f)) comment(candidate) else ""
        val hasComment = note.isNotEmpty()
        val look = chosenLook
        val touched = index == pressedIndex || index == highlighted
        val inset = (h - dp(ROW_DP)) / 2f
        val box = chosenBox(slot, inset, hasComment)
        if (look != null) {
            look.paint(canvas, box, chosen, touched, dp(BOX_RADIUS_DP), dp(BOX_RADIUS_DP))
        } else if (touched || (chosen && style.firstBackground)) {
            paint.color = ColorUtils.compositeColors(colorHighlight, colorBar)
            canvas.drawRoundRect(box, dp(BOX_RADIUS_DP), dp(BOX_RADIUS_DP), paint)
        }
        val number = if (numberByPage) pages.numberOnPage(page, index)?.toString() else null
        if (number != null) {
            labelPaint.color = colorLabel
            labelPaint.typeface = regularTypeface
            labelPaint.textSize = resources.smallTextSize(9f)
            canvas.drawText(number, left + dp(4f), inset + dp(15f), labelPaint)
        }
        val theme = if (chosen) look?.text ?: colorChosen else colorText
        textPaint.color = style.textColor(chosen, theme)
        val padding = prepareText(index)
        if (look != null && chosen) textPaint.typeface = mediumTypeface
        val fm = textPaint.fontMetrics
        val cy = (if (hasComment) h / 2f - dp(COMMENT_LIFT_DP) else middle) - (fm.ascent + fm.descent) / 2f
        val shownText = textPaint.keepingTail(candidate.label, cellWidth - padding + ROUNDING)
        canvas.drawText(shownText, slot.centerX(), cy, textPaint)
        if (hasComment) {
            commentPaint.color = colorComment
            val baseline = commentBaseline()
            val room = cellWidth - dp(COMMENT_PADDING_DP)
            val words = if (commentPaint.measureText(note) <= room) note else note.withoutCode()
            val fitted = commentPaint.fit(words, room, commentPaint.textSize)
            canvas.drawText(fitted, slot.centerX(), baseline, commentPaint)
        }
    }

    private fun chosenBox(slot: RectF, inset: Float, hasComment: Boolean): RectF {
        val center = slot.centerY()
        val tall = if (hasComment) slot.height() - 2 * (inset + dp(COMMENT_BOX_INSET_DP)) else dp(BOX_DP)
        val half = min(tall / 2f, center)
        return RectF(slot.left, center - half, slot.right, center + half)
    }

    private fun slotAt(x: Float, y: Float): Int =
        slots.firstOrNull { (_, area) -> x < viewport && area.contains(x, y) }?.first ?: -1

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = spoken

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        spoken.hover(event) || super.dispatchHoverEvent(event)

    private fun turns(): List<Pair<String, () -> Unit>> {
        val back = context.getString(R.string.candidates_spoken_previous) to ::prevPage
        val forward = context.getString(R.string.candidates_spoken_next) to ::nextPage
        return listOfNotNull(
            back.takeIf { page > 0 },
            forward.takeIf { candidates.isNotEmpty() && pages.start(page + 1) != null }
        )
    }

    private val endLabel: Int
        get() = if (suggesting) R.string.clip_offer_close else R.string.candidates_spoken_expand

    private fun spokenSlots(): List<SpokenNode> {
        val hidden = withheldFromSpeech(context, secretField)
        val turns = turns()
        val words = slots.filter { it.first < candidates.size }.map { (index, area) ->
            val candidate = candidates[index]
            val note = comment(candidate)
            val said = listOf(candidate.label, note).filter { it.isNotEmpty() }.joinToString("，")
            val bounds = RectF(maxOf(0f, area.left), 0f, minOf(viewport, area.right), area.bottom)
            SpokenNode(
                bounds = bounds,
                name = if (hidden) context.getString(R.string.key_spoken_hidden) else said,
                click = { listener?.onCandidateSelected(index) },
                longClick = if (hidden) null else ({ pressLong(index, bounds) }),
                selected = !suggesting && index == (highlighted.takeIf { it >= 0 } ?: 0),
                actions = turns,
                content = listOf(candidate.text, said)
            )
        }
        val expand = SpokenNode(expandRect, context.getString(endLabel), {
            listener?.onExpand()
        }).takeIf { !expandRect.isEmpty }
        val typing = SpokenNode(
            bounds = RectF(0f, 0f, viewport, height.toFloat()),
            name = if (hidden) context.getString(R.string.key_spoken_hidden) else preedit,
            click = { listener?.onExpand() },
            content = listOf("typing", preedit)
        ).takeIf { candidates.isEmpty() && preedit.isNotEmpty() }
        return listOfNotNull(typing) + words + listOfNotNull(expand)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (candidates.isEmpty()) return
        if (page > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        if (pages.start(page + 1) != null) {
            info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        }
        info.isScrollable = page > 0 || pages.start(page + 1) != null
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> nextPage().let { true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> prevPage().let { true }
        else -> super.performAccessibilityAction(action, arguments)
    }

    private fun pressLong(index: Int, slot: RectF) {
        val origin = IntArray(2).also(::getLocationOnScreen)
        val word = candidates.getOrNull(index) ?: return
        listener?.onCandidateLongPress(index, word.text, origin[0] + slot.centerX(), origin[1] + slot.centerY())
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        scroll.track(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = x
                downRawX = event.rawX
                downRawY = event.rawY
                longPressFired = false
                stoppedCoasting = scroll.stop()
                held =
                    if (stoppedCoasting ||
                        expandRect.contains(x, y)
                    ) {
                        null
                    } else {
                        slotAt(x, y).let { PressedCandidate.at(it, candidates.getOrNull(it)?.text) }
                    }
                if (pressedIndex >= 0) mainHandler.postDelayed(longPressRunnable, 450)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!scroll.dragging && draggedFarEnough(event)) startDragging(x)
                if (scroll.dragging) {
                    scroll.dragTo(x)
                    split = null
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longPressRunnable)
                if (!scroll.dragging && draggedFarEnough(event)) {
                    startDragging(x)
                    scroll.dragTo(x)
                }
                if (scroll.dragging) {
                    split = null
                    scroll.release()
                    return true
                }
                release(x, y)
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longPressRunnable)
                held = null
                scroll.release()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun draggedFarEnough(event: MotionEvent): Boolean =
        style.swipePaging && candidates.isNotEmpty() && !expandRect.contains(downX, 0f) &&
            !longPressFired && scroll.drags(event.x - downX)

    private fun startDragging(x: Float) {
        mainHandler.removeCallbacks(longPressRunnable)
        held = null
        parent?.requestDisallowInterceptTouchEvent(true)
        scroll.beginDrag(scroll.dragOrigin(downX, x))
    }

    private fun release(x: Float, y: Float) {
        val pressed = held
        held = null
        invalidate()
        if (stoppedCoasting) return scroll.rest()
        if (longPressFired || abs(x - downX) > width * SWIPE_SHARE) return
        val listener = listener ?: return
        if (expandRect.contains(x, y)) return listener.onExpand()
        val stayed = y >= -scroll.slop && y <= height + scroll.slop
        val kept = pressed?.takeIf { stayed }
        val index = kept?.indexIn(candidates.size) { candidates[it].text } ?: slotAt(x, y)
        if (index >= 0) {
            InputFeedbacks.sound(context, SoundEffect.STANDARD)
            listener.onCandidateSelected(index)
        } else if (pressed == null && candidates.isEmpty() && preedit.isNotEmpty()) {
            listener.onExpand()
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    @Suppress("DEPRECATION")
    private fun sp(value: Float): Float = value * resources.displayMetrics.scaledDensity

    private companion object {
        val EXPAND_ICON = R.drawable.ic_material_expand_more
        const val ROW_DP = TopRowHeight.BASE_DP
        const val MAX_TEXT_ROW_SHARE = 0.8f
        const val START_INSET_DP = 3.5f
        const val CELL_PADDING_DP = 25f
        const val BOX_DP = 33f
        const val BOX_RADIUS_DP = 5f
        const val COMMENT_LIFT_DP = 8f
        const val COMMENT_BOTTOM_DP = 6f
        const val COMMENT_ROOM_SHARE = 0.25f
        const val COMMENT_PADDING_DP = 6f
        const val COMMENT_BOX_INSET_DP = 2f
        const val EXPAND_DP = 47f
        const val DEFAULT_LENGTH = 6
        const val SWIPE_SHARE = 0.12f
        const val ROUNDING = 0.5f
        const val MIN_CELL_DP = 49f
        const val WIDEST_NUMBER = "8"
    }
}
