package app.msime.android.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.msime.android.R
import app.msime.android.theme.ThemeManager
import kotlin.math.abs

private const val TEXT_INSET = 14f
private const val TEXT_SP = 13f
private const val CARET_INSET_DP = 4f
private const val CARET_WIDTH_DP = 1.5f
private const val UNDERLINE_DROP_DP = 3.5f
private const val ELLIPSIS = "…"
private const val TEXT_SHARE = 0.7f

class PreeditChip @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    companion object {
        const val HEIGHT_DP = 26f
        const val CORNER_DP = 12f
    }

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outline = Path()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var text = ""
    private var caret: Int? = null
    private var placeable = false
    var underlined = 0
        private set
    var swapped: List<Int> = emptyList()
        private set
    var onTap: ((Int) -> Unit)? = null
    var secretField = false
    var ground: Int
        get() = bgPaint.color
        set(value) {
            bgPaint.color = value
            invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    init {
        val pal = ThemeManager.keyboardPalette(context)
        textPaint.color = pal.candidateText
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.strokeWidth = resources.displayMetrics.density
        textPaint.typeface = ThemeManager.keyboardTypeface(context, false)
    }

    fun refreshColors() {
        val pal = ThemeManager.keyboardPalette(context)
        textPaint.color = pal.candidateText
        textPaint.typeface = ThemeManager.keyboardTypeface(context, false)
        requestLayout()
        invalidate()
    }

    fun setText(
        value: String?,
        caretAt: Int? = null,
        underline: Int = 0,
        swapped: List<Int> = emptyList(),
        placeable: Boolean = caretAt != null
    ) {
        this.placeable = placeable
        val next = value ?: ""
        val nextCaret = caretAt?.coerceIn(0, next.length)
        val nextUnderline = underline.coerceIn(0, next.length)
        if (next == text && nextCaret == caret && nextUnderline == underlined && swapped == this.swapped) return
        underlined = nextUnderline
        this.swapped = swapped
        text = next
        sendAccessibilityEvent(AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED)
        caret = nextCaret
        requestLayout()
        invalidate()
    }

    fun getText(): String = text

    private fun spokenText(): String = if (text.isNotEmpty() && withheldFromSpeech(context, secretField)) {
        context.getString(R.string.key_spoken_hidden)
    } else {
        text
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.contentDescription = spokenText()
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.contentDescription = spokenText()
    }

    @Suppress("DEPRECATION")
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val density = resources.displayMetrics.density
        textPaint.textSize = minOf(TEXT_SP * resources.displayMetrics.scaledDensity, HEIGHT_DP * density * TEXT_SHARE)
        val textWidth = textPaint.measureText(text)
        val natural = Math.ceil((textWidth + 2 * TEXT_INSET * density).toDouble()).toInt()
        setMeasuredDimension(
            resolveSize(natural, widthMeasureSpec),
            resolveSize(Math.round(HEIGHT_DP * density), heightMeasureSpec)
        )
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val corner = dp(CORNER_DP)
        outline.rewind()
        outline.addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            floatArrayOf(0f, 0f, corner, corner, 0f, 0f, 0f, 0f),
            Path.Direction.CW
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawPath(outline, bgPaint)
        if (text.isEmpty()) return
        val metrics = textPaint.fontMetrics
        val baseline = (height - metrics.ascent - metrics.descent) / 2f
        val under = baseline + dp(UNDERLINE_DROP_DP)
        val from = shownFrom()
        val shown = shownText(from)
        canvas.drawText(shown, dp(TEXT_INSET), baseline, textPaint)
        if (underlined > from) {
            val end =
                dp(TEXT_INSET) +
                    textPaint.measureText(shown, 0, underlined - from + shown.length - (text.length - from))
            canvas.drawLine(dp(TEXT_INSET), under, end, under, textPaint)
        }
        val lead = shown.length - (text.length - from)
        for (letter in swapped) {
            if (letter < from || letter >= text.length) continue
            val start = dp(TEXT_INSET) + textPaint.measureText(shown, 0, letter - from + lead)
            val end = dp(TEXT_INSET) + textPaint.measureText(shown, 0, letter - from + lead + 1)
            canvas.drawLine(start, under, end, under, textPaint)
        }
        val at = caret ?: return
        val x = dp(TEXT_INSET) + textPaint.measureText(shown, 0, at - from + shown.length - (text.length - from))
        val half = dp(CARET_WIDTH_DP) / 2f
        canvas.drawRect(x - half, dp(CARET_INSET_DP), x + half, height - dp(CARET_INSET_DP), textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val listener = onTap
        if (listener == null || !placeable) return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP) listener(indexAt(event.x))
        return true
    }

    private fun room(): Float = width - dp(2 * TEXT_INSET)

    private fun shownFrom(): Int {
        if (textPaint.measureText(text) <= room()) return 0
        val tail = textPaint.tailStart(text, room() - textPaint.measureText(ELLIPSIS))
        return minOf(tail, caret ?: tail)
    }

    private fun shownText(from: Int): String = if (from == 0) text else ELLIPSIS + text.substring(from)

    private fun indexAt(x: Float): Int {
        val target = x - dp(TEXT_INSET)
        val from = shownFrom()
        val shown = shownText(from)
        val lead = shown.length - (text.length - from)
        return (from..text.length).minBy { abs(textPaint.measureText(shown, 0, it - from + lead) - target) }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
