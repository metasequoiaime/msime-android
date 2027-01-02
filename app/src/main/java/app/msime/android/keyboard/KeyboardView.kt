/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 *
 * Interaction model (press preview, long-press alt keyboard, swipe symbols,
 * key repeat, sound/haptic feedback, theme tokens) adapted from fcitx5-android
 * input/keyboard/KeyView.kt, CustomGestureView.kt, KeyDef.kt, KeyDefPreset.kt.
 * Layout geometry keeps the measured Gboard proportions of this project.
 */
package app.msime.android.keyboard

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeProvider
import android.view.animation.AnimationUtils
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.input.InputFeedbacks
import app.msime.android.panels.ToolbarTool
import app.msime.android.settings.LetterKeyCase
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.choose
import app.msime.android.settings.read
import app.msime.android.skin.SkinDesign
import app.msime.android.theme.ThemeManager
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private const val IDLE_SPACE_SLIDE_DP = 22f
private const val FUNCTION_WORD_SP = 15f
private const val FUNCTION_LATIN_SP = 16f

internal const val SLIDE_OPEN_DP = 12f

internal enum class SlideReach(val arm: Float, val keep: Float) {
    HELD(12f, 8f),
    SLID(36f, 24f)
}

class KeyboardView : View {
    interface Listener {
        fun onKey(key: KeyboardLayouts.Key, action: Int)

        fun holdWasFelt(): Boolean = false
        fun cursorMoved(): Boolean = true
        fun cursorStride(): CursorStride = CursorStride(12f)
        fun movesCursor(): Boolean = false
        fun holdsSpace(): Boolean = movesCursor()
        fun onCursorPad(open: Boolean) {}
        fun onHeightChanged()
        fun onSymbolSwiped() {}
        fun onLanding(landing: Landing) {}
        fun onHoldReleased(key: KeyboardLayouts.Key, cancelled: Boolean): Boolean = true

        fun canCancelHold(): Boolean = false
        fun onTalk() {}
        fun onRepeat(key: KeyboardLayouts.Key): Boolean {
            onKey(key, KeyboardLayouts.ACTION_TAP)
            return true
        }
        fun spellingHeld(): Boolean = false
        fun canClear(spellingOnly: Boolean): Boolean = false
        fun onClear(spellingOnly: Boolean): Boolean = false
        fun recoverOffered(): Boolean = false
        fun onClearArmed(armed: Boolean) {}
        fun eraseBegins(): EraseStops? = null
        fun eraseTo(count: Int): Boolean = false
        fun eraseEnds(cancelled: Boolean) {}
        fun canRecover(): Boolean = false
        fun onRecover() {}
    }

    private var colorBg = 0
    private var colorKey = 0
    private var colorKeyPressed = 0
    private var colorFn = 0
    private var colorFnPressed = 0
    private var colorAccent = 0
    private var colorAccentPressed = 0
    private var colorOnAccent = 0
    private var colorAction = 0
    private var colorActionPressed = 0
    private var colorOnAction = 0
    private var colorText = 0
    private var colorSub = 0
    private var colorFnText = 0
    private var colorIcon = 0
    private var colorKeyShadow = 0
    private var colorSpace = 0
    private var colorSpacePressed = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val facePath = Path()
    private val ink = Rect()

    private var regularTypeface: Typeface = Typeface.DEFAULT
    private var mediumTypeface: Typeface = Typeface.DEFAULT_BOLD
    private val shiftDrawings = HashMap<Int, Drawable?>()
    private var iconDelete: Drawable? = null
    private var iconEnter: Drawable? = null
    private var iconSearch: Drawable? = null
    private var iconArrow: Drawable? = null
    private var iconGlobe: Drawable? = null
    private var iconMood: Drawable? = null
    private var iconMic: Drawable? = null

    private var enterIcon = "enter"
    private var enterIsSearch = false
    private var enterWord: Int? = null

    private var layout = KeyboardLayout.QWERTY
    private var rows: List<List<KeyboardLayouts.Key>> = ArrayList()
    private val keyRects = ArrayList<List<RectF>>()

    private var pointer = NO_POINTER
    private val strays = StrayTouches(resources.displayMetrics.density)
    private var pressedKey: KeyboardLayouts.Key? = null

    var leadingFraction = 0f
        set(value) {
            if (field == value) return
            field = value
            relayoutIfSized()
            invalidate()
        }

    internal val shownRows: List<List<KeyboardLayouts.Key>> get() = rows
    val shownLayout: KeyboardLayout
        get() = layout
    private var alternatives: KeyAlternatives? = null
    private var pressedRect: RectF? = null
    private var landing: Landing? = null
    private var downX = 0f
    private var downY = 0f
    private var longPressFired = false
    private var repeating = false
    private var clearsSpelling = false
    private var clearArmed = false
    private var undoArmed = false
    private var slideReach = SlideReach.HELD
    private var clearTried = false
    private var undoTried = false
    private var offersClear = false
    private var offersUndo = false
    private var slidUp = false
    private var fingerX = 0f
    private var fingerY = 0f
    private var repeats = 0
    private var eraseAsked = false
    private var brushedAt = 0L
    private var lastLetterAt: Long? = null
    var fingerRestingAbove = false
    private var slidOnPopup = false
    private var swiped = false
    private var swipeAction = -1
    private var shiftActive = false
    private var chineseState = true
    private var standsIn = false
    var spaceTellsWhatItPicks = false
    var symbolsLocked = false
        set(value) {
            if (field == value) return
            field = value
            spoken.changed()
            invalidate()
        }
    var talksOnSpace = false
        set(value) {
            if (field == value) return
            field = value
            spoken.changed()
            invalidate()
        }
    private var languageLabel = "拼音"
    var languageBadge = "中"
        private set
    private var otherLanguageBadge: String? = null
    private var spelling = KeySpelling()
    private val symbolSlide = SymbolSlide()
    private val cursorPad = CursorPad(PadHost())
    private val slideFace = SlideFace()
    private val languagePair = LanguagePair { invalidate() }
    private val composingChinese get() = spelling.chinese
    private val shiftSeparates get() = spelling.separates && !shiftActive
    private val separatorKey = KeyboardLayouts.Key.fn("分词", KeyAction.Separator, 1f)
    private var newlineAllowed = false
    private var columnReach = 0f
    private var swipeTable = SwipeTable(emptyMap())
    private var chinesePunctuation = true
    private var fullWidth = false
    private var markFaces: Map<Char, String> = emptyMap()
    private var literalField = false

    private val spoken = SpokenNodes(this, ::spokenKeys)
    var secretField = false
        set(value) {
            field = value
            spoken.changed()
        }
    private var skin: SkinDrawing? = null
    val skinDesign: SkinDesign? get() = skin?.design

    private var keyPopup: KeyPopup? = null
    private val cancelSlide = CancelSlide(this) { keyPopup }
    private lateinit var settings: SettingsStore

    private var keyRadiusPx = 0f
    private var askedHMarginPx = 0f
    private var askedVMarginPx = 0f
    private var narrowestCellPx = 0f
    private var shortestCellPx = 0f
    private var widestHMarginPx = 0f
    private var widestVMarginPx = 0f
    private val keyHMarginPx get() = minOf(askedHMarginPx, widestHMarginPx)
    private val keyVMarginPx get() = minOf(askedVMarginPx, widestVMarginPx)
    private var columnTighteningDp = 0f
    private var keySize = 1f
    private var letterScale = 1f
    private var labelScale = 1f
    private var letterFit = 1f
    var gauge: (Paint, String, Rect) -> Float = { paint, text, bounds ->
        paint.getTextBounds(text, 0, text.length, bounds)
        paint.measureText(text)
    }
    private val asDesigned get() = keySize == 1f && letterScale == 1f && labelScale == 1f
    private var rowTighteningDp = 0f
    private var keyBorder = false
    private var keyBorderStroke = false
    private var popupOnKeyPress = true
    private var keyCornerHints = false
    private var shiftCornerHint = false
    private var letterCase = LetterKeyCase.LOWER
    private val lettersUpper: Boolean
        get() = letterCase == LetterKeyCase.UPPER || (letterCase == LetterKeyCase.UPPER_IN_CHINESE && chineseState)
    private var spaceNamed = true
    private var microphoneOnSpace = true
    private var nineLettersUpper = true
    private var swipeSymbolDirection = SettingsStore.SWIPE_SYMBOL_DOWN
    private var swipeTurnsKey = true
    private var swipeShowsBubble = false
    private var bubbled: KeyboardLayouts.Key? = null
    private var spaceSwipeCursor = true
    private var longPressDelay = 300
    private var cursorQuietUntil = 0L
    private var keyboardHeightPercent = 0

    var draggedHeight: Int? = null
        set(value) {
            if (field == value) return
            field = value
            requestLayout()
        }

    private var compactRows = false
    private val mainHandler = Handler(Looper.getMainLooper())

    private val ruler = EraseRuler(resources.displayMetrics.density, mainHandler, RulerHost())

    private val longPressRunnable = Runnable {
        val key = pressedKey ?: return@Runnable
        longPressFired = true
        letSlideGo(key, typed = false)
        val answersLater = key.action == KeyAction.Space
        if (!answersLater) InputFeedbacks.haptic(this@KeyboardView, true)
        val offered = offeredBy(key)
        val popup = keyPopup
        val rect = pressedRect
        if (offered != null && popup != null && rect != null) {
            alternatives = offered
            popup.dismissPreview()
            popup.showAltKeyboard(overlayRect(popup, rect), offered.labels, offered.ranked, offered.icons)
        } else {
            if (key.action !is KeyAction.Letter) popup?.dismissPreview()
            listener?.onKey(key, KeyboardLayouts.ACTION_LONG_PRESS)
        }
        if (answersLater && listener?.holdWasFelt() != true) InputFeedbacks.haptic(this@KeyboardView, true)
        if (answersLater && holdOpensPad()) openPad()
    }

    private val repeatRunnable = object : Runnable {
        override fun run() {
            val key = pressedKey
            if (key == null || key.action != KeyAction.Delete) return
            if (!repeating) {
                if (!clearShowing && listener?.canRecover() == true && holdForUndo()) return
                if (!slidUp && !undoArmed && openRuler(fingerX, held = true)) return offerSlide(undo = false)
                repeating = true
                InputFeedbacks.haptic(this@KeyboardView, true)
                offerSlide(undo = false)
                if (clearShowing && raised > dp(slideReach.keep)) slidUp = true
            }
            if (clearArmed || undoArmed || slidUp) return
            if (listener?.onRepeat(key) != false) mainHandler.postDelayed(this, repeatInterval())
        }
    }

    private fun holdForUndo(): Boolean {
        InputFeedbacks.haptic(this, true)
        offerSlide(undo = true)
        if (!clearShowing) return false
        if (listener?.canClear(clearsSpelling) == true) {
            mainHandler.postDelayed(repeatRunnable, longPressDelay.toLong())
        }
        return true
    }

    private var listener: Listener? = null

    constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
        init(context)
    }

    constructor(context: Context) : super(context) {
        init(context)
    }

    private fun init(context: Context) {
        settings = SettingsStore(context)
        loadPrefs(context)
        applyPalette(context)
        setBackgroundColor(Color.TRANSPARENT)
        isHapticFeedbackEnabled = false
        isSoundEffectsEnabled = false
        textPaint.textAlign = Paint.Align.CENTER
        subPaint.textAlign = Paint.Align.CENTER
        loadFonts(context)
        iconDelete = ContextCompat.getDrawable(context, R.drawable.ic_key_backspace)
        iconEnter = ContextCompat.getDrawable(context, R.drawable.ic_material_keyboard_return)
        iconSearch = ContextCompat.getDrawable(context, R.drawable.ic_material_search)
        iconArrow = ContextCompat.getDrawable(context, R.drawable.ic_material_arrow_forward)
        iconGlobe = ContextCompat.getDrawable(context, R.drawable.ic_material_language)
        iconMic = ContextCompat.getDrawable(context, R.drawable.ic_mic)
        iconMood = ContextCompat.getDrawable(context, R.drawable.ic_material_mood)
    }

    private fun loadFonts(context: Context) {
        regularTypeface = ThemeManager.keyboardTypeface(context, false)
        mediumTypeface = ThemeManager.keyboardTypeface(context, true)
        textPaint.typeface = regularTypeface
        subPaint.typeface = regularTypeface
    }

    private fun loadPrefs(context: Context) {
        keyRadiusPx = dp(ThemeManager.keyRadiusDp(context).toFloat())
        val hMargin = ThemeManager.keyHMarginDp(context)
        val vMargin = ThemeManager.keyVMarginDp(context)
        askedHMarginPx = dp(maxOf(0, hMargin).toFloat())
        askedVMarginPx = dp(maxOf(0, vMargin).toFloat())
        columnTighteningDp = minOf(0, hMargin) * 2f
        rowTighteningDp = minOf(0, vMargin) * 2f
        keySize = settings.keySize()
        letterScale = settings.keyLetterScale()
        labelScale = settings.keyLabelScale()
        keyBorder = ThemeManager.keyBorder(context)
        keyBorderStroke = ThemeManager.keyBorderStroke(context)
        popupOnKeyPress = settings.popupOnKeyPress()
        keyCornerHints = settings.keyCornerHints()
        shiftCornerHint = settings.shiftCornerHint()
        letterCase = settings.letterKeyCase()
        spaceNamed = settings.spaceLabelShown()
        microphoneOnSpace = !settings.voiceKeyOnToolbar()
        nineLettersUpper = settings.nineKeyLettersUpper()
        swipeSymbolDirection = settings.swipeSymbolDirection()
        swipeTurnsKey = settings.swipeTurnsKey()
        swipeShowsBubble = settings.swipeShowsBubble()
        spaceSwipeCursor = settings.spaceSwipeCursor()
        longPressDelay = settings.longPressDelay()
        keyboardHeightPercent = ThemeManager.keyboardHeightPercent(context)
    }

    fun standInForBottomRow(
        source: KeyboardView,
        substitute: (List<KeyboardLayouts.Key>) -> List<KeyboardLayouts.Key>?
    ): Boolean {
        val row = source.rows.lastOrNull()?.let(substitute) ?: return false
        val cell = source.keyRects.lastOrNull()?.firstOrNull() ?: return false
        if (cell.height() <= 0f) return false
        chinesePunctuation = source.chinesePunctuation
        fullWidth = source.fullWidth
        swipeTable = source.swipeTable
        chineseState = source.chineseState
        languageLabel = source.languageLabel
        languageBadge = source.languageBadge
        otherLanguageBadge = source.otherLanguageBadge
        newlineAllowed = source.newlineAllowed
        enterIcon = source.enterIcon
        enterWord = source.enterWord
        enterIsSearch = source.enterIsSearch
        standsIn = true
        leadingFraction = if (source.layout.standsOnColumns) source.leadingFraction else 0f
        setLayout(source.layout.onlyRow(row))
        draggedHeight = Math.round(cell.height() + dp(BOTTOM_INSET_DP))
        return true
    }

    fun setSwipeSymbols(table: SwipeTable, chinesePunctuation: Boolean, fullWidth: Boolean) {
        swipeTable = table
        this.chinesePunctuation = chinesePunctuation
        this.fullWidth = fullWidth
        spoken.changed()
        invalidate()
    }

    fun refreshColors() {
        val context = context
        settings = SettingsStore(context)
        loadPrefs(context)
        applyPalette(context)
        loadFonts(context)
        keyPopup?.refreshColors()
        requestLayout()
        invalidate()
    }

    private fun applyPalette(context: Context) {
        val pal = ThemeManager.keyboardPalette(context)
        colorBg = pal.keyboardColor
        colorKey = pal.keyBackground
        colorKeyPressed = pal.keyPressed
        colorFn = pal.altKeyBackground
        colorFnPressed = pal.fnPressed
        colorAccent = pal.accentKeyBackground
        colorAccentPressed = pal.fnPressed
        colorOnAccent = pal.accentKeyText
        colorAction = pal.activeBackground
        colorActionPressed = ColorUtils.compositeColors(pal.keyPressHighlight, pal.activeBackground)
        colorOnAction = pal.activeForeground
        colorText = pal.keyText
        useSkin(ThemeManager.keyboardSkin(context))
        if (skin == null) deepenFunctionKeys(pal)
        colorSub = if (skin == null) pal.altKeyText else pal.candidateComment
        colorFnText = if (skin == null) FunctionFace.ink(colorFn, pal) else pal.altKeyText
        colorIcon = pal.keyText
        colorKeyShadow = borderColour(pal)
        colorSpace = pal.spaceBar
        colorSpacePressed = pal.keyPressed
        subPaint.color = colorSub
    }

    private fun deepenFunctionKeys(pal: ThemeManager.Palette) {
        colorFn = FunctionFace.of(pal.altKeyBackground, pal)
        colorFnPressed = ColorUtils.compositeColors(pal.keyPressHighlight, colorFn)
        colorAccent = FunctionFace.of(pal.accentKeyBackground, pal)
        colorAccentPressed = ColorUtils.compositeColors(pal.keyPressHighlight, colorAccent)
    }

    private fun borderColour(pal: ThemeManager.Palette): Int {
        val window = ColorUtils.compositeColors(pal.backgroundColor, Color.BLACK)
        val behind = ColorUtils.compositeColors(pal.keyboardColor, window)
        val own = ColorUtils.compositeColors(pal.keyShadow, behind)
        if (ColorUtils.calculateContrast(own, behind) >= BORDER_CONTRAST) return pal.keyShadow
        return ColorUtils.setAlphaComponent(pal.keyText, BORDER_ALPHA)
    }

    private fun useSkin(design: SkinDesign?) {
        if (design == skin?.design) return
        skin = design?.let { SkinDrawing(it, resources.displayMetrics.density) }
    }

    fun setListener(listener: Listener?) {
        this.listener = listener
    }

    fun setKeyPopup(popup: KeyPopup?) {
        keyPopup = popup
        popup?.refreshColors()
    }

    fun setLanguage(space: String, badge: String, chinese: Boolean = false, other: String? = null) {
        if (space != languageLabel || badge != languageBadge || chinese != chineseState ||
            other != otherLanguageBadge
        ) {
            chineseState = chinese
            languageLabel = space
            if (badge != languageBadge) languagePair.changed(otherLanguageBadge, badge)
            languageBadge = badge
            otherLanguageBadge = other
            spoken.changed()
            invalidate()
        }
    }

    fun setSpelling(next: KeySpelling) {
        if (spelling != next) {
            spelling = next
            spoken.changed()
            invalidate()
        }
    }

    fun setNewlineAllowed(allowed: Boolean) {
        if (newlineAllowed != allowed) {
            newlineAllowed = allowed
            spoken.changed()
            invalidate()
        }
    }

    fun columnBounds(width: Int, height: Int): Rect {
        val right = Math.round(width * leadingFraction)
        if (layout.columnRows >= rows.size) return Rect(0, 0, right, height)
        val usableH = height - dp(BOTTOM_INSET_DP)
        val spill = spill(usableH)
        val reach = layout.columnReach(rows.size, usableH - 2 * spill, rowGap())
        val cell = RectF(dp(layout.sideInsetDp), spill, right + keyHMarginPx, spill + reach)
        return faceRect(cell, RectF()).let {
            Rect(Math.round(it.left), Math.round(it.top), Math.round(it.right), Math.round(it.bottom))
        }
    }

    val columnCornerRadius: Float
        get() = if (layout.columnRows >= rows.size) 0f else keyRadiusPx

    fun setEnterIcon(icon: String?, word: Int? = null) {
        val next = icon ?: "enter"
        if (next != enterIcon || word != enterWord) {
            enterWord = word
            enterIcon = next
            enterIsSearch = "search" == next
            spoken.changed()
            invalidate()
        }
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != VISIBLE) abandonClear()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (!isShown) abandonClear()
    }

    override fun onDetachedFromWindow() {
        abandonClear()
        super.onDetachedFromWindow()
    }

    fun holdsTyping(): Boolean = pressingTypingKey() || strays.withheld != null

    fun abandonOtherPresses() {
        if (pointer != NO_POINTER && !pressingTypingKey()) cancelPress()
    }

    private fun pressingTypingKey(): Boolean {
        if (pointer == NO_POINTER || longPressFired || repeating || ruler.open || clearShowing) return false
        val action = pressedKey?.action ?: return false
        return action != KeyAction.Delete && action != KeyAction.Enter
    }

    fun abandonPress() {
        strays.forget()
        if (pointer != NO_POINTER) cancelPress()
    }

    private fun abandonClear() {
        if (ruler.open || clearShowing || cursorPad.open) cancelPress()
    }

    fun setLayout(layout: KeyboardLayout) {
        abandonClear()
        this.layout = layout
        skin?.forgetMotions()
        symbolSlide.clear()
        val given = layout.rows()
        val joins = !standsIn && layout != KeyboardLayout.NINE_KEY
        rows = if (joins && settings.choose(SettingKeys.AndroidSymbolNumberKeys) == "combined") {
            KeyboardLayouts.combined(given)
        } else {
            given
        }
        keyRects.clear()
        for (row in rows) {
            keyRects.add(List(row.size) { RectF() })
        }
        relayoutIfSized()
        spoken.changed()
        requestLayout()
        invalidate()
    }

    private fun relayoutIfSized() {
        if (width > 0 && height > 0) {
            layoutRects(width, height)
        }
    }

    var shiftLocked = false
        set(value) {
            if (field == value) return
            field = value
            spoken.changed()
            invalidate()
        }

    internal val shiftGlyph: Int
        get() = when {
            !shiftActive -> R.drawable.ic_key_shift
            shiftLocked -> R.drawable.ic_key_shift_lock
            else -> R.drawable.ic_key_shift_on
        }

    fun setShiftActive(active: Boolean) {
        shiftActive = active
        spoken.changed()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val chosen = draggedHeight
            ?: Math.round(resources.displayMetrics.heightPixels * keyboardHeightPercent / 100f)
        val height = if (chosen > 0) chosen else fitToScreen(Math.round(dp(layout.heightDp) + dp(BOTTOM_INSET_DP)))
        setMeasuredDimension(width, height)
    }

    private fun fitToScreen(natural: Int): Int {
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return natural
        val share = if (rows.size >= TALL_LAYOUT_ROWS) LANDSCAPE_SHARE_TALL else LANDSCAPE_SHARE
        return minOf(natural, Math.round(resources.displayMetrics.heightPixels * share))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        layoutRects(w, h)
        listener?.onHeightChanged()
    }

    private fun layoutRects(w: Int, h: Int) {
        val usableH = h - dp(BOTTOM_INSET_DP)
        compactRows = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val gap = rowGap()
        val columns = tightened(layout.columnGapDp, columnTighteningDp)
        widestVMarginPx = WIDEST_INSET_SHARE * layout.rowHeight(rows.size, usableH, gap)
        val spill = spill(usableH)
        val room = usableH - 2 * spill
        layout.place(rows, keyRects, w.toFloat(), room, dp(1f), gap / dp(1f), w * leadingFraction, columns)
        val cells = keyRects.flatten()
        cells.forEach { it.offset(0f, spill) }
        narrowestCellPx = cells.minOfOrNull { it.width() } ?: 0f
        shortestCellPx = cells.minOfOrNull { it.height() } ?: 0f
        widestHMarginPx = WIDEST_INSET_SHARE * narrowestCellPx
        if (leadingFraction > 0f && layout.standsOnColumns) {
            keyRects.lastOrNull()?.firstOrNull()?.let {
                it.right = w * leadingFraction + keyHMarginPx
            }
        }
        columnReach =
            if (layout.columnRows >= rows.size) h.toFloat() else spill + layout.columnReach(rows.size, room, gap)
        keepBackGestureOffDelete()
    }

    private fun keepBackGestureOffDelete() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        systemGestureExclusionRects = rows.zip(keyRects).flatMap { (keys, cells) ->
            keys.zip(cells).filter { (key, _) -> key.action == KeyAction.Delete }
                .map { (_, cell) -> Rect().also(cell::roundOut) }
        }
    }

    private fun rowGap(): Float {
        val sideways = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        return dp(tightened(if (sideways) LANDSCAPE_ROW_GAP_DP else layout.rowGapDp, rowTighteningDp))
    }

    private fun tightened(gapDp: Float, byDp: Float): Float = maxOf(minOf(gapDp, TIGHTEST_GAP_DP), gapDp + byDp)

    private fun appearanceRect(cell: RectF, out: RectF): RectF {
        out.set(
            cell.left + keyHMarginPx,
            cell.top + keyVMarginPx,
            cell.right - keyHMarginPx,
            cell.bottom - keyVMarginPx
        )
        return out
    }

    private fun resized(face: RectF): RectF {
        if (keySize == 1f) return face
        val gap = dp(tightened(layout.columnGapDp, columnTighteningDp))
        val across = (gap + 2 * keyHMarginPx - dp(TIGHTEST_GAP_DP)).coerceAtLeast(0f)
        face.inset(maxOf(narrowestCellPx * (1 - keySize), -across) / 2f, -taller(shortestCellPx) / 2f)
        return face
    }

    private fun taller(cellHeight: Float): Float {
        val along = (rowGap() + 2 * keyVMarginPx - faceGrowth() - dp(TIGHTEST_GAP_DP)).coerceAtLeast(0f)
        return minOf(cellHeight * (keySize - 1), along)
    }

    private fun spill(usableH: Float): Float =
        (taller(layout.rowHeight(rows.size, usableH, rowGap())) / 2f - keyVMarginPx).coerceAtLeast(0f)

    private fun faceRect(cell: RectF, out: RectF): RectF {
        appearanceRect(cell, out)
        out.bottom += faceGrowth()
        return resized(out)
    }

    class Edge(val side: Float, val below: Float, val keyRadius: Float)

    val edge: Edge?
        get() {
            val lowest = keyRects.lastOrNull()?.takeIf { it.isNotEmpty() } ?: return null
            val first = faceRect(lowest.first(), RectF())
            val last = faceRect(lowest.last(), RectF())
            return Edge(minOf(first.left, width - last.right), height - first.bottom, keyRadiusPx)
        }

    private fun faceGrowth(): Float {
        if (skin != null) return 0f
        return (rowGap() - dp(LANDSCAPE_ROW_GAP_DP)).coerceIn(0f, dp(FACE_GROWTH_DP))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        letterFit = lettersFit()
        val drawRect = RectF()
        val now = SystemClock.uptimeMillis()
        val sliding = symbolSlide.advance(
            AnimationUtils.currentAnimationTimeMillis(),
            ValueAnimator.areAnimatorsEnabled()
        )
        val ink = cursorPad.ink(now, ValueAnimator.areAnimatorsEnabled())
        if (ink < 1f) drawKeys(canvas, drawRect, now, blank = true)
        if (ink > 0f) {
            val layer = if (ink < 1f) canvas.saveLayerAlpha(null, (ink * OPAQUE).toInt()) else canvas.save()
            drawKeys(canvas, drawRect, now, blank = false)
            canvas.restoreToCount(layer)
        }
        if (ink > 0f && ink < 1f) postInvalidateOnAnimation()
        drawRuler(canvas, now)
        slideBubble()
        if (sliding) postInvalidateOnAnimation()
        val skin = skin ?: return
        skin.halos(canvas, now, strokePaint, colorAccent, ::findRect)
        if (skin.moving(now)) postInvalidateOnAnimation()
    }

    private fun drawKeys(canvas: Canvas, drawRect: RectF, now: Long, blank: Boolean) {
        for (r in rows.indices) {
            for (c in rows[r].indices) {
                val key = rows[r][c]
                faceRect(keyRects[r][c], drawRect)
                val saved = canvas.save()
                skin?.pose(canvas, key, drawRect, now)
                drawKey(canvas, key, drawRect, blank)
                canvas.restoreToCount(saved)
            }
        }
    }

    private fun labelLift(keyHeight: Float): Float {
        if (!compactRows) return 0f
        return crampedLabelLift(keyHeight, subPaint.fontMetrics.descent, dp(SUB_LABEL_BASELINE_DP))
    }

    private fun drawFace(canvas: Canvas, key: KeyboardLayouts.Key, drawRect: RectF) {
        val pressed = key === pressedKey ||
            (key.action == KeyAction.Shift && shiftActive) ||
            (key.action == KeyAction.SymbolLock && symbolsLocked)
        val radius = keyRadiusPx
        val bgColor = faceColour(key, pressed)
        if (keyBorder && !keyBorderStroke) drawShadow(canvas, drawRect, radius, bgColor)
        paint.color = bgColor
        canvas.drawRoundRect(drawRect, radius, radius, paint)
        if (keyBorder && keyBorderStroke) {
            strokePaint.style = Paint.Style.STROKE
            strokePaint.strokeWidth = maxOf(1f, dp(1f))
            strokePaint.color = colorKeyShadow
            canvas.drawRoundRect(drawRect, radius, radius, strokePaint)
        }
    }

    private fun faceColour(key: KeyboardLayouts.Key, pressed: Boolean = false): Int {
        val circle = "circle" == key.icon
        val isEnter = key.action == KeyAction.Enter
        val isSpace = key.action == KeyAction.Space
        return if (isEnter && shownWord() != null) {
            if (pressed) colorActionPressed else colorAction
        } else if (circle || isEnter) {
            if (pressed) colorAccentPressed else colorAccent
        } else if (isSpace) {
            if (pressed) colorSpacePressed else colorSpace
        } else if (functionFaced(key)) {
            if (pressed) colorFnPressed else colorFn
        } else {
            if (pressed) colorKeyPressed else colorKey
        }
    }

    private fun functionFaced(key: KeyboardLayouts.Key) = key.function && key.action !is KeyAction.Punctuation

    private fun drawShadow(canvas: Canvas, face: RectF, radius: Float, faceColour: Int) {
        val saved = canvas.save()
        if (Color.alpha(faceColour) < OPAQUE) {
            facePath.reset()
            facePath.addRoundRect(face, radius, radius, Path.Direction.CW)
            canvas.clipOutPath(facePath)
        }
        paint.color = colorKeyShadow
        val drop = dp(SHADOW_DP)
        canvas.drawRoundRect(face.left, face.top + drop, face.right, face.bottom + drop, radius, radius, paint)
        canvas.restoreToCount(saved)
    }

    private fun drawKey(canvas: Canvas, key: KeyboardLayouts.Key, drawRect: RectF, blank: Boolean) {
        val cornerHints = layout.cornerHints
        val circle = "circle" == key.icon
        val isEnter = key.action == KeyAction.Enter
        val isSpace = key.action == KeyAction.Space
        val skin = skin
        val skinned = skin?.key(
            canvas,
            key,
            drawRect,
            shiftActive,
            marksBesideLanguage(),
            held = !layout.bubbles && key === pressedKey
        )
        if (skin == null) drawFace(canvas, key, drawRect)
        if (blank) return
        if (isSpace) {
            if (showsSpaceLabel()) drawSpace(canvas, drawRect, skinned?.ink)
            return
        }
        val functionText = skinned?.ink ?: colorFnText
        val textColor = skinned?.ink ?: if (circle || isEnter) {
            colorOnAccent
        } else if (functionFaced(key)) {
            colorFnText
        } else {
            colorText
        }

        if (key.action == KeyAction.Shift) return drawShift(canvas, key, drawRect, functionText)
        if (key.action == KeyAction.Retype) {
            drawFunctionWord(canvas, retypeFace(), drawRect, functionText)
            return
        }
        if (namesLetters(key)) {
            drawLetterGroup(canvas, key, drawRect, textColor)
            return
        }
        val word = if (isEnter) faceWord() else null
        if (word != null) {
            val ink = skinned?.ink ?: if (shownWord() != null) colorOnAction else colorOnAccent
            drawFunctionWord(canvas, context.getString(word), drawRect, ink)
            return
        }
        if (key.icon.isNotEmpty() && !circle && (!namesLanguage(key) || key.icon == "globe")) {
            val icon = if (isEnter) shownEnter() else key.icon
            val iconColor = skinned?.ink ?: if (circle || isEnter) {
                colorOnAccent
            } else if (key.function) {
                colorFnText
            } else {
                colorIcon
            }
            drawIcon(canvas, icon, drawRect, iconColor)
            return
        }
        if (skin == null && showsMoodComma(key)) {
            drawMoodComma(canvas, drawRect, textColor, printed(key))
            return
        }
        textPaint.color = textColor
        textPaint.typeface = regularTypeface
        val cx = drawRect.centerX()
        val cy = drawRect.centerY()
        val otherBadge = otherLanguageBadge
        if (namesLanguage(key) && otherBadge != null) {
            val behind = ThemeManager.keyboardPalette(context).keyboardColor
            val face = skinned?.face?.let { ColorUtils.setAlphaComponent(it.color, (it.opacity * OPAQUE).toInt()) }
                ?: faceColour(key)
            textPaint.typeface = regularTypeface
            val inks = textColor to faintInk(textColor, face, behind)
            val scale = LanguagePair.Scale(resources.displayMetrics.density, sp(groupScale(drawRect, PAIR_HEIGHT_DP)))
            languagePair.draw(canvas, textPaint, drawRect, languageBadge to otherBadge, inks, scale)
            return
        }
        var label = printed(key)
        if (namesLanguage(key)) label = languageBadge
        if (capitalised(key.action)) label = shifted(key.action, label)
        if (cornerHints && key.subLabel.isNotEmpty() && key.action is KeyAction.Letter) {
            subPaint.color = colorSub
            subPaint.typeface = regularTypeface
            subPaint.textSize = labelSp(11f)
            textPaint.textSize = letterSp(LETTER_SP) * letterFit
            val progress = if (swipeTurnsKey) symbolSlide.progress(key) else 0f
            if (progress > 0f) return drawSlide(canvas, label, cornerSymbol(key), drawRect, progress)
            if (keyCornerHints) drawCorner(canvas, cornerSymbol(key), drawRect)
            val fm = textPaint.fontMetrics
            drawLabel(canvas, label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        } else if (!cornerHints && key.subLabel.isNotEmpty() && !key.function) {
            subPaint.color = colorSub
            subPaint.typeface = regularTypeface
            val letterSize = letterSp(HINTED_LETTER_SP) * letterFit
            val fit = stackFit(drawRect, letterSize, labelSp(HINT_SP))
            subPaint.textSize = labelSp(HINT_SP) * fit
            textPaint.textSize = letterSize * fit
            val lift = labelLift(drawRect.height())
            val letterGrowth = if (asDesigned) 0f else textPaint.textSize - sp(HINTED_LETTER_SP)
            val hintGrowth = if (asDesigned) 0f else subPaint.textSize - sp(HINT_SP)
            val fm = textPaint.fontMetrics
            val middle = cy - dp(5f) - lift - hintGrowth / 2f
            drawLabel(canvas, label, cx, middle - (fm.ascent + fm.descent) / 2f, textPaint)
            val foot = cy + dp(SUB_LABEL_BASELINE_DP) - lift + (letterGrowth + hintGrowth) / 2f
            drawLabel(canvas, hint(key), cx, foot, subPaint)
        } else if (key.function && namesAnAction(key.action) && label.any(Char::isLetterOrDigit)) {
            drawFunctionWord(canvas, label, drawRect, textColor)
        } else {
            val textSize = plainSp(key, label)
            if (typesLetters(key.action)) {
                textPaint.textSize = letterSp(textSize) * letterFit
            } else {
                textPaint.textSize = labelSp(textSize)
                keepWithin(drawRect, label)
            }
            val fm = textPaint.fontMetrics
            drawLabel(canvas, label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }
    }

    private fun plainSp(key: KeyboardLayouts.Key, label: String): Float = when {
        key.action == KeyAction.Digit('0') -> 20f
        key.action is KeyAction.Punctuation && label.length == 1 -> if (label in LOW_MARKS) LOW_MARK_SP else MARK_SP
        key.function || namesLanguage(key) -> 18f
        label.length > 2 -> 14f
        key.action is KeyAction.Letter -> LETTER_SP
        else -> MARK_SP
    }

    private fun lettersFit(): Float {
        if (asDesigned) return 1f
        val face = RectF()
        var fit = 1f
        textPaint.typeface = regularTypeface
        for ((row, cells) in rows.zip(keyRects)) {
            for ((key, cell) in row.zip(cells)) {
                val grouped = namesLetters(key) && key.action != KeyAction.Digit('1')
                if (!grouped && !typesLetters(key.action)) continue
                val printed = printed(key)
                val label = when {
                    grouped -> letterFace(key)
                    capitalised(key.action) -> shifted(key.action, printed)
                    else -> printed
                }
                val size = when {
                    grouped -> LETTER_GROUP_SP
                    key.subLabel.isEmpty() -> plainSp(key, label)
                    layout.cornerHints -> LETTER_SP
                    else -> HINTED_LETTER_SP
                }
                textPaint.textSize = letterSp(size)
                fit = minOf(fit, fitting(faceRect(cell, face), label))
            }
        }
        return fit
    }

    private fun fitting(face: RectF, label: String): Float {
        val wide = gauge(textPaint, label, ink)
        val padding = 2 * dp(FACE_PADDING_DP)
        return minOf(
            1f,
            (face.width() - padding) / maxOf(1f, wide),
            (face.height() - padding) / maxOf(1, ink.height())
        )
    }

    private fun stackFit(face: RectF, letter: Float, hint: Float): Float =
        if (asDesigned) 1f else minOf(1f, (face.height() - dp(STACK_PADDING_DP)) / (letter + hint))

    private fun groupScale(face: RectF, heightDp: Float): Float {
        if (asDesigned) return 1f
        val room = minOf(face.width(), face.height()) - 2 * dp(FACE_PADDING_DP)
        return minOf(labelScale, room / dp(heightDp))
    }

    private fun showsSpaceLabel(): Boolean = when (layout) {
        KeyboardLayout.NUMBER_GRID, KeyboardLayout.NUMBER_PAGE, KeyboardLayout.NUMBERS,
        KeyboardLayout.DATE_TIME, KeyboardLayout.FIELD_NUMBER, KeyboardLayout.FIELD_PHONE,
        KeyboardLayout.FIELD_DATETIME -> false

        else -> true
    }

    private fun drawSpace(canvas: Canvas, rect: RectF, skinInk: Int?) {
        val label = if (skin == null && (spaceNamed || spaceTellsWhatItPicks)) languageLabel else ""
        textPaint.typeface = regularTypeface
        textPaint.textSize = labelSp(SPACE_NAME_SP)
        val name = textPaint.measureText(label)
        val icon = dp(SPACE_MIC_DP * labelScale)
        val gap = if (label.isEmpty()) 0f else dp(SPACE_MIC_GAP_DP)
        val group = icon + gap + name
        val mic = iconMic?.takeIf {
            talksOnSpace && microphoneOnSpace && group + 2 * dp(SPACE_INSET_DP) <= rect.width()
        }
        if (label.isNotEmpty()) {
            val shift = if (mic == null) 0f else icon + gap
            textPaint.color = colorText
            textPaint.getTextBounds(label, 0, 1, ink)
            drawLabel(canvas, label, rect.centerX() + shift / 2f, rect.centerY() - ink.exactCenterY(), textPaint)
        }
        if (mic == null) return
        val left = rect.centerX() - group / 2f
        val top = rect.centerY() - icon * MIC_GLYPH_MIDDLE
        mic.setTint(ColorUtils.setAlphaComponent(skinInk ?: colorText, SPACE_MIC_ALPHA))
        mic.setBounds(left.roundToInt(), top.roundToInt(), (left + icon).roundToInt(), (top + icon).roundToInt())
        mic.draw(canvas)
    }

    private fun showsMoodComma(key: KeyboardLayouts.Key): Boolean =
        key.action == KeyAction.Punctuation(',') && key.label == "，" && key.function

    private fun drawMoodComma(canvas: Canvas, rect: RectF, ink: Int, label: String) {
        val cx = rect.centerX()
        val scale = groupScale(rect, MOOD_GROUP_DP)
        val size = dp(18f * scale)
        val top = rect.centerY() - dp(15.5f * scale)
        iconMood?.let {
            it.setTint(ink)
            it.setBounds(
                Math.round(cx - size / 2f),
                Math.round(top),
                Math.round(cx + size / 2f),
                Math.round(top + size)
            )
            it.draw(canvas)
        }
        textPaint.color = ink
        textPaint.typeface = regularTypeface
        textPaint.textSize = sp(LOW_MARK_SP * scale)
        val fm = textPaint.fontMetrics
        val cy = rect.centerY() + dp(7.5f * scale)
        drawLabel(canvas, label, cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun namesAnAction(action: KeyAction): Boolean =
        action !is KeyAction.Punctuation && action !is KeyAction.Digit && action != KeyAction.Language

    private fun drawFunctionWord(canvas: Canvas, label: String, rect: RectF, ink: Int) {
        val size = if (label.all { it.code < ASCII_END }) FUNCTION_LATIN_SP else FUNCTION_WORD_SP
        drawCentred(canvas, label, rect, ink, size, mediumTypeface)
    }

    private fun drawCentred(
        canvas: Canvas,
        label: String,
        rect: RectF,
        ink: Int,
        size: Float,
        face: Typeface = regularTypeface
    ) {
        textPaint.color = ink
        textPaint.typeface = face
        textPaint.textSize = labelSp(size)
        keepWithin(rect, label)
        val fm = textPaint.fontMetrics
        drawLabel(canvas, label, rect.centerX(), rect.centerY() - (fm.ascent + fm.descent) / 2f, textPaint)
    }

    private fun drawLetterGroup(canvas: Canvas, key: KeyboardLayouts.Key, rect: RectF, ink: Int) {
        subPaint.color = colorSub
        subPaint.typeface = regularTypeface
        subPaint.textSize = labelSp(11f)
        drawCorner(canvas, key.label, rect)
        if (key.action == KeyAction.Digit('1')) {
            drawCentred(canvas, letterFace(key), rect, ink, if (composingChinese) LETTER_GROUP_SP else 16f)
            return
        }
        textPaint.color = ink
        textPaint.typeface = regularTypeface
        textPaint.textSize = letterSp(LETTER_GROUP_SP) * letterFit
        val fm = textPaint.fontMetrics
        val baseline = rect.centerY() - (fm.ascent + fm.descent) / 2f
        drawLabel(canvas, letterFace(key), rect.centerX(), baseline, textPaint)
    }

    private fun namesLetters(key: KeyboardLayouts.Key): Boolean =
        !layout.cornerHints && key.action is KeyAction.Digit && key.subLabel.isNotEmpty()

    private fun letterFace(key: KeyboardLayouts.Key): String = when {
        key.action != KeyAction.Digit('1') ->
            if (nineLettersUpper) key.subLabel.uppercase(Locale.ROOT) else key.subLabel

        composingChinese -> separatorFace()

        else -> hint(key)
    }

    private fun separatorFace(): String = context.getString(R.string.key_face_separator)

    private fun retypeFace(): String = context.getString(
        when {
            spelling.composing -> R.string.key_face_retype
            newlineAllowed -> R.string.key_face_newline
            else -> R.string.key_face_emoji
        }
    )

    private fun drawLabel(canvas: Canvas, label: String, x: Float, baseline: Float, ink: Paint) {
        val across = if (InkCentred.applies(label)) InkCentred.place(ink, label, x, baseline).x else x
        skin?.label(canvas, label, across, baseline, ink) ?: canvas.drawText(label, across, baseline, ink)
    }

    private fun drawSlide(canvas: Canvas, label: String, symbol: String, rect: RectF, progress: Float) {
        val fm = textPaint.fontMetrics
        val middle = rect.centerY() - (fm.ascent + fm.descent) / 2f
        val letter = SlideGlyph(label, textPaint, slideFace.centreOf(label, rect.centerX(), middle, textPaint))
        val saved = canvas.save()
        skin?.clip(canvas) ?: canvas.clipRect(rect)
        slideFace.drawLetter(canvas, letter, rect, progress, slideDirection)
        canvas.restoreToCount(saved)
        drawArriving(canvas, symbol, rect, progress, keyCornerHints)
    }

    private fun drawArriving(canvas: Canvas, symbol: String, rect: RectF, progress: Float, hinted: Boolean) {
        val across = cornerMiddle(symbol, rect)
        val baseline = cornerBaseline(rect)
        val inward = skin?.let { it.cornerInset(symbol, across, baseline, subPaint) }
        val printed = hinted && (skin == null || inward != null)
        val corner = slideFace.centreOf(symbol, across - (inward ?: 0f), baseline + (inward ?: 0f), subPaint)
        val saved = canvas.save()
        skin?.clip(canvas) ?: canvas.clipRect(rect)
        slideFace.drawSymbol(canvas, SlideGlyph(symbol, subPaint, corner), rect, progress, textPaint, printed)
        canvas.restoreToCount(saved)
    }

    private fun drawShift(canvas: Canvas, key: KeyboardLayouts.Key, rect: RectF, color: Int) {
        val face = {
            if (shiftSeparates) {
                drawCentred(canvas, separatorFace(), rect, color, 16f)
            } else {
                drawIcon(canvas, key.icon, rect, color)
            }
        }
        if (!cutsSpelling(key)) return face()
        subPaint.color = colorSub
        subPaint.typeface = regularTypeface
        subPaint.textSize = labelSp(11f)
        val progress = if (swipeTurnsKey) symbolSlide.progress(key) else 0f
        if (progress == 0f) {
            if (shiftCornerHint && symbolSwipe() != null) drawCorner(canvas, SPELLING_CUT, rect)
            return face()
        }
        slideFace.drawLeaving(canvas, rect, progress, slideDirection, face)
        textPaint.color = color
        textPaint.typeface = regularTypeface
        textPaint.textSize = letterSp(LETTER_SP) * letterFit
        drawArriving(canvas, SPELLING_CUT, rect, progress, shiftCornerHint)
    }

    private fun cornerMiddle(symbol: String, rect: RectF): Float {
        subPaint.getTextBounds(symbol, 0, symbol.length, ink)
        return rect.right - dp(CORNER_INSET_DP) - ink.right + subPaint.measureText(symbol) / 2f
    }

    private fun cornerBaseline(rect: RectF): Float =
        rect.top + dp(CORNER_TOP_DP + (CORNER_BASELINE_DP - CORNER_TOP_DP) * labelScale)

    private fun drawCorner(canvas: Canvas, symbol: String, rect: RectF) {
        val x = cornerMiddle(symbol, rect)
        val baseline = cornerBaseline(rect)
        skin?.corner(canvas, symbol, x, baseline, subPaint) ?: canvas.drawText(symbol, x, baseline, subPaint)
    }

    private fun drawIcon(canvas: Canvas, icon: String, rect: RectF, color: Int) {
        val drawable = when (icon) {
            "shift" -> shiftDrawings.getOrPut(shiftGlyph) { ContextCompat.getDrawable(context, shiftGlyph) }
            "delete" -> iconDelete
            "enter" -> iconEnter
            "search" -> iconSearch
            "send", "next", "go" -> iconArrow
            "globe" -> iconGlobe
            else -> return
        } ?: return
        val half = dp(ICON_HALF_DP * groupScale(rect, 2 * ICON_HALF_DP))
        val cx = rect.centerX()
        val cy = rect.centerY()
        drawable.setTint(color)
        drawable.setBounds(
            Math.round(cx - half),
            Math.round(cy - half),
            Math.round(cx + half),
            Math.round(cy + half)
        )
        drawable.draw(canvas)
    }

    override fun getAccessibilityNodeProvider(): AccessibilityNodeProvider = spoken

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        spoken.hover(event) || super.dispatchHoverEvent(event)

    private fun spokenKeys(): List<SpokenNode> {
        val hidden = withheldFromSpeech(context, secretField)
        return rows.indices.flatMap { r ->
            rows[r].indices.map { c -> spokenKey(rows[r][c], keyRects[r][c], hidden) }
        }
    }

    private fun spokenKey(key: KeyboardLayouts.Key, cell: RectF, hidden: Boolean): SpokenNode {
        val secret = hidden && typesText(key.action)
        val alternatives = if (secret) null else offeredBy(key)
        val said = spokenName(key)
        val talks = key.action == KeyAction.Space && talksOnSpace
        val longPressable = !secret && alternatives == null && key.action != KeyAction.Delete
        return SpokenNode(
            bounds = cell,
            name = if (secret) context.getString(R.string.key_spoken_hidden) else said,
            click = { listener?.onKey(acting(key), KeyboardLayouts.ACTION_TAP) },
            longClick = if (talks) {
                { listener?.onTalk() }
            } else if (longPressable) {
                { listener?.onKey(key, KeyboardLayouts.ACTION_LONG_PRESS) }
            } else {
                null
            },
            longClickName = if (talks) context.getString(R.string.voice_mic) else null,
            selected = (key.action == KeyAction.Shift && shiftActive) ||
                (key.action == KeyAction.SymbolLock && symbolsLocked),
            actions = if (key.action == KeyAction.Delete) {
                deleteActions()
            } else if (cutsSpelling(key)) {
                cutActions()
            } else {
                alternatives?.labels.orEmpty().map { label -> label to { type(alternatives!!, label) } }
            },
            content = listOf(key.action, talks, said, alternatives?.labels.orEmpty().toList(), spelling.composing)
        )
    }

    private fun clearAll() {
        val listener = listener ?: return
        clear(listener, listener.spellingHeld())
    }

    private fun deleteActions(): List<Pair<String, () -> Unit>> {
        val clear = context.getString(R.string.clear_action) to ::clearAll
        if (listener?.canRecover() != true) return listOf(clear)
        return listOf(clear, context.getString(R.string.undo_by_sliding) to ::undo)
    }

    private fun clear(listener: Listener, spellingOnly: Boolean) {
        val cleared = listener.onClear(spellingOnly)
        spoken.changed()
        if (cleared && listener.recoverOffered()) {
            announceForAccessibility(context.getString(R.string.clear_undo_spoken))
        }
    }

    private fun undo() {
        listener?.onRecover()
        spoken.changed()
    }

    private fun spokenShift(): Int = when {
        shiftSeparates -> R.string.key_spoken_separator
        !shiftActive -> R.string.key_spoken_shift
        shiftLocked -> R.string.key_spoken_shift_locked
        else -> R.string.key_spoken_shift_once
    }

    private fun spokenName(key: KeyboardLayouts.Key): String {
        val words = context
        return when {
            key.action == KeyAction.Delete -> words.getString(R.string.key_spoken_delete)

            key.action == KeyAction.Enter -> words.getString(spokenEnter())

            key.action == KeyAction.Shift -> words.getString(spokenShift())

            key.action == KeyAction.Space -> if (languageLabel == words.getString(R.string.key_spoken_space)) {
                languageLabel
            } else {
                words.getString(R.string.key_spoken_space_in, languageLabel)
            }

            namesLanguage(key) -> words.getString(R.string.key_spoken_language, languageBadge)

            key.label == "?123" || key.action == KeyAction.Symbols -> words.getString(R.string.key_spoken_symbols)

            key.action == KeyAction.NumberPage || key.action == KeyAction.NumberGrid ->
                words.getString(R.string.key_spoken_numbers)

            key.action == KeyAction.PanelSearch -> words.getString(R.string.panel_search)

            key.action == KeyAction.Retype -> retypeFace()

            key.action == KeyAction.Digit('1') && composingChinese && namesLetters(key) ->
                words.getString(R.string.key_spoken_separator)

            !layout.cornerHints && key.subLabel.isNotEmpty() && !key.function -> "${printed(key)} ${hint(key)}"

            else -> displayLabel(key)
        }
    }

    private fun shownEnter(): String = if (spelling.confirms) "enter" else enterIcon

    private fun acting(key: KeyboardLayouts.Key, gesture: Int = KeyboardLayouts.ACTION_TAP): KeyboardLayouts.Key =
        if (key.action == KeyAction.Shift && shiftSeparates && gesture != shiftSwipe()) separatorKey else key

    private fun cutsSpelling(key: KeyboardLayouts.Key): Boolean = key.action == KeyAction.Shift &&
        layout.cornerHints && layout !== KeyboardLayout.ROMAJI && layout !== KeyboardLayout.JIS

    private fun cutSpelling(listener: Listener) {
        val cut = if (spelling.composing) separatorKey else CUT_AS_TEXT
        listener.onKey(cut, KeyboardLayouts.ACTION_TAP)
    }

    private fun cutActions(): List<Pair<String, () -> Unit>> {
        if (!spelling.composing || shiftSeparates) return emptyList()
        return listOf(context.getString(R.string.key_spoken_separator) to { listener?.let(::cutSpelling) })
    }

    private fun shownWord(): Int? = enterWord.takeUnless { spelling.confirms }

    private fun faceWord(): Int? =
        shownWord() ?: R.string.key_face_confirm.takeIf { spelling.confirms && spelling.chinese }

    private fun capitalised(action: KeyAction): Boolean = shiftActive || when (action) {
        is KeyAction.Letter -> lettersUpper
        is KeyAction.Group -> lettersUpper
        else -> false
    }

    private fun spokenEnter(): Int = faceWord() ?: when (shownEnter()) {
        "search" -> R.string.key_spoken_search
        "send" -> R.string.key_spoken_send
        "next" -> R.string.key_spoken_next
        "go" -> R.string.key_spoken_go
        else -> R.string.key_spoken_enter
    }

    private fun offeredBy(key: KeyboardLayouts.Key): KeyAlternatives? {
        val japanese = layout === KeyboardLayout.ROMAJI || layout === KeyboardLayout.JIS
        if (japanese && (key.action == KeyAction.Punctuation(',') || key.action == KeyAction.Punctuation('.'))) {
            return KeyAlternatives.marks(PunctuationMarks.JAPANESE) {
                markFace(it) ?: PunctuationMarks.japaneseFace(it)
            }
        }
        if (key.action == KeyAction.Punctuation('.') && key.alternates.isEmpty()) {
            return KeyAlternatives.marks(PunctuationMarks.BUBBLE, ::bubbleFace)
        }
        if (showsMoodComma(key)) return KeyAlternatives.tools(COMMA_TOOLS) { context.getString(it.title) }
        val printed = if (key.action is KeyAction.Letter) factorySymbol(key) else ""
        return KeyAlternatives.of(key.action, key.alternates, printed, chinesePunctuation)?.shownAs(::typedForm)
    }

    private fun factorySymbol(key: KeyboardLayouts.Key): String {
        val letter = (key.action as KeyAction.Letter).char.toString()
        return swipeTable.entries[letter] ?: key.subLabel
    }

    private fun type(offered: KeyAlternatives, label: String) {
        listener?.onKey(
            KeyboardLayouts.Key(label, "", offered.action(label), 1f, false),
            KeyboardLayouts.ACTION_TAP
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    strays.forget()
                    if (cursorPad.open) cancelPress()
                }
                arrive(event.getPointerId(index), contactAt(event, index))
            }

            MotionEvent.ACTION_MOVE -> {
                slideWithheld(event)
                val moved = event.findPointerIndex(pointer)
                if (moved >= 0) {
                    val x = event.getX(moved)
                    val y = event.getY(moved)
                    drag(x, y, x + event.rawX - event.getX(0), y + event.rawY - event.getY(0))
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                lift(event.getPointerId(index), contactAt(event, index))

            MotionEvent.ACTION_CANCEL -> {
                strays.forget()
                cancelPress()
            }

            else -> return super.onTouchEvent(event)
        }
        return true
    }

    internal fun strayAbove(touch: Contact): Boolean =
        strays.strayAbove(touch, pointer != NO_POINTER && targetOf(pressedKey) == TouchTarget.TYPING)

    private fun arrive(id: Int, touch: Contact) {
        if (cursorPad.hasTheKeyboard(SystemClock.uptimeMillis())) return
        strays.withheld?.let { if (strays.precedes(it.contact, touch)) typeWithheld() }
        val target = targetOf(keyAt(touch.x, touch.y))
        when (strays.arrive(touch, target, pointer != NO_POINTER, swiped, width.toFloat())) {
            Arrival.IGNORE -> return

            Arrival.WITHHOLD -> strays.withhold(id, touch)

            Arrival.REPLACE -> {
                cancelPress()
                take(id, touch)
            }

            Arrival.PRESS -> {
                interrupt()
                take(id, touch)
            }
        }
    }

    private fun interrupt() {
        if (!brushed && (ruler.open || clearShowing)) cancelPress() else release(interrupted = true)
    }

    private fun take(id: Int, touch: Contact) {
        pointer = id
        press(touch.x, touch.y)
        strays.press(touch, targetOf(pressedKey))
    }

    private fun lift(id: Int, touch: Contact) {
        val withheld = strays.withheld
        if (withheld != null && withheld.pointer == id) {
            if (strays.rested(withheld.contact, touch.time)) strays.takeWithheld() else typeWithheld()
        }
        strays.lift(touch)
        if (id != pointer) return
        release()
    }

    private fun typeWithheld() {
        val touch = strays.takeWithheld()?.contact ?: return
        if (strays.pressedBefore(touch)) interrupt()
        val key = keyAt(touch.x, touch.y) ?: return
        val listener = listener ?: return
        if (key.action is KeyAction.Letter) lastLetterAt = SystemClock.uptimeMillis()
        strays.typedWithheld(touch)
        InputFeedbacks.haptic(this, false)
        InputFeedbacks.sound(context, soundEffectFor(key))
        landingOn(rows, keyRects, key, touch.x, touch.y)?.let(listener::onLanding)
        listener.onKey(acting(key), KeyboardLayouts.ACTION_TAP)
    }

    private fun slideWithheld(event: MotionEvent) {
        val withheld = strays.withheld ?: return
        val index = event.findPointerIndex(withheld.pointer)
        if (index < 0) return
        val slop = dp(SWIPE_SLOP_DP)
        val across = event.getX(index) - withheld.contact.x
        val down = event.getY(index) - withheld.contact.y
        if (Math.abs(across) <= slop && Math.abs(down) <= slop) return
        strays.takeWithheld()
        interrupt()
        take(withheld.pointer, withheld.contact)
    }

    private fun targetOf(key: KeyboardLayouts.Key?): TouchTarget = when {
        key == null -> TouchTarget.OTHER
        key.action == KeyAction.Delete || key.action == KeyAction.Enter -> TouchTarget.GUARDED
        printsSymbol(key.action) -> TouchTarget.TYPING
        else -> TouchTarget.OTHER
    }

    private fun press(x: Float, y: Float) {
        downX = x
        downY = y
        longPressFired = false
        repeating = false
        swiped = false
        slidOnPopup = false
        bubbled = null
        swipeAction = -1
        slidUp = false
        slideReach = SlideReach.HELD
        clearTried = false
        undoTried = false
        repeats = 0
        eraseAsked = false
        brushedAt = 0L
        fingerX = x
        fingerY = y
        pressedRect = null
        val key = keyAt(x, y)
        pressedKey = key
        if (key == null) return
        if (key.action is KeyAction.Letter) lastLetterAt = SystemClock.uptimeMillis()
        pressedRect = findRect(key)
        landing = landingOn(rows, keyRects, key, x, y)
        skin?.press(key, SystemClock.uptimeMillis(), ValueAnimator.areAnimatorsEnabled())
        InputFeedbacks.haptic(this, false)
        InputFeedbacks.sound(context, soundEffectFor(key))
        val popup = keyPopup
        val rect = pressedRect
        if (popup != null && rect != null && popupOnKeyPress) {
            if (popsPreview(key)) {
                popup.showPreview(
                    overlayRect(popup, rect),
                    if (namesLetters(key)) letterFace(key) else previewLabel(key)
                )
            }
        }
        if (key.action == KeyAction.Delete) {
            clearsSpelling = listener?.spellingHeld() == true
            mainHandler.postDelayed(repeatRunnable, longPressDelay.toLong())
        } else {
            mainHandler.postDelayed(longPressRunnable, longPressDelay.toLong())
        }
        invalidate()
    }

    private fun drag(x: Float, y: Float, rawX: Float, rawY: Float) {
        val key = pressedKey ?: return
        val popup = keyPopup
        if (popup != null && popup.isAltShowing) {
            val slide = dp(POPUP_SLOP_DP)
            if (Math.abs(x - downX) > slide || Math.abs(y - downY) > slide) slidOnPopup = true
            if (slidOnPopup) popup.onMove(popup.toOverlayX(rawX), popup.toOverlayY(rawY))
            return
        }
        fingerX = x
        fingerY = y
        val dx = x - downX
        val dy = y - downY
        openBySliding(key, dx)
        if (key.action == KeyAction.Delete && slideRuler(x, dx, dy)) return
        if (clearShowing && slidPastKeep()) {
            slidUp = true
            mainHandler.removeCallbacks(repeatRunnable)
        }
        val slop = dp(SWIPE_SLOP_DP)
        if (longPressFired && key.action == KeyAction.Space) aimCancel(dx)
        if (key.action == KeyAction.Space && spaceSwipeCursor) return slidePad(x, y)
        val sliding = slideSymbol(key, dx / dp(1f), dy / dp(1f))
        if (!swiped) {
            if (Math.abs(dx) > slop || Math.abs(dy) > slop) {
                mainHandler.removeCallbacks(longPressRunnable)
                if (!sliding || !swipeShowsBubble) popup?.dismissPreview()
            }
            swipeIntent(key.action, dx / dp(1f), dy / dp(1f), reachTowards(key, dy))?.let { follow(key, it) }
        }
        if (clearShowing) aimSlide()
    }

    private val slideDirection: Int get() = if (symbolSwipe() == KeyboardLayouts.ACTION_SWIPE_UP) -1 else 1

    private fun reachTowards(key: KeyboardLayouts.Key, down: Float): SymbolReach =
        if (turnsIntoSymbol(key) && down * slideDirection > 0f) symbolReach(key.action) else LETTER_REACH

    private fun slideSymbol(key: KeyboardLayouts.Key, across: Float, down: Float): Boolean {
        if (longPressFired || !turnsIntoSymbol(key)) return false
        val along = down * slideDirection
        val reach = symbolReach(key.action)
        if (swiped) {
            if (along >= reach.backDp) return true
            swiped = false
            swipeAction = -1
        }
        val progress = slideProgress(across, along, reach)
        if (progress > 0f && key.action == KeyAction.Shift) mainHandler.removeCallbacks(longPressRunnable)
        showSlideBubble(key, progress)
        symbolSlide.follow(key, progress, AnimationUtils.currentAnimationTimeMillis())
        invalidate()
        return progress > 0f
    }

    private fun showSlideBubble(key: KeyboardLayouts.Key, progress: Float) {
        val popup = keyPopup ?: return
        if (progress == 0f) {
            if (!popupOnKeyPress) popup.dismissPreview()
        } else if (!swipeShowsBubble) {
            popup.dismissPreview()
        } else {
            val rect = pressedRect
            val stands = popup.isPreviewShowing && bubbled === key
            if (!stands && rect != null) popup.showPreview(overlayRect(popup, rect), previewLabel(key))
            bubbled = key
        }
    }

    private fun slideBubble() {
        val key = bubbled ?: return
        keyPopup?.slidePreview(cornerSymbol(key), symbolSlide.progress(key), slideDirection)
    }

    private fun turnsIntoSymbol(key: KeyboardLayouts.Key): Boolean {
        val swipe = symbolSwipe() ?: return false
        if (cutsSpelling(key)) return true
        if (spelling.quickMode || !layout.cornerHints) return false
        return SwipeSymbols.symbolFor(key, swipe, swipe) != null && cornerSymbol(key).isNotEmpty()
    }

    private fun letSlideGo(key: KeyboardLayouts.Key, typed: Boolean) {
        symbolSlide.letGo(key, typed, AnimationUtils.currentAnimationTimeMillis())
        invalidate()
    }

    private fun aimCancel(across: Float) {
        if (!cancelSlide.showing && listener?.canCancelHold() != true) return
        cancelSlide.follow(
            { popup -> pressedRect?.let { overlayRect(popup, RectF(width / 2f, it.top, width / 2f, it.bottom)) } },
            raised,
            across
        )
    }

    private fun follow(key: KeyboardLayouts.Key, intent: Int) {
        swiped = true
        swipeAction = intent
        if (key.action != KeyAction.Delete || repeating) return
        if (intent == KeyboardLayouts.ACTION_SWIPE_UP) {
            slidUp = true
            return
        }
        mainHandler.removeCallbacks(repeatRunnable)
        InputFeedbacks.haptic(this, false)
    }

    private val clearShowing: Boolean get() = keyPopup?.isClearShowing == true

    private val raised: Float get() = downY - fingerY

    private fun repeatInterval(): Long =
        if (clearShowing && repeats++ < SLOW_REPEATS) SLOW_REPEAT_INTERVAL_MS else REPEAT_INTERVAL_MS

    private fun openBySliding(key: KeyboardLayouts.Key, across: Float) {
        if (key.action != KeyAction.Delete || repeating || ruler.open) return
        val up = !clearTried && slidFar(raised, across)
        val down = !undoTried && slidFar(-raised, across)
        if (!up && !down) return
        if (up) clearTried = true else undoTried = true
        if (clearShowing) return
        if (down && listener?.canRecover() != true) return
        slideReach = SlideReach.SLID
        offerSlide(undo = true)
        if (!clearShowing) return
        slidUp = true
        mainHandler.removeCallbacks(repeatRunnable)
    }

    private fun slidFar(distance: Float, across: Float): Boolean =
        distance > dp(SLIDE_OPEN_DP) && distance >= Math.abs(across)

    private fun slidPastKeep(): Boolean =
        (offersClear && raised > dp(slideReach.keep)) || (offersUndo && -raised > dp(slideReach.keep))

    private fun offerSlide(undo: Boolean) {
        val popup = keyPopup ?: return
        val rect = pressedRect ?: return
        val listener = listener ?: return
        offersClear = listener.canClear(clearsSpelling)
        offersUndo = undo && listener.canRecover()
        clearArmed = false
        undoArmed = false
        if (!offersClear && !offersUndo) return popup.dismissClear()
        popup.dismissPreview()
        popup.showSlide(overlayRect(popup, rect), offersClear, offersUndo)
        if (offersClear) announceForAccessibility(context.getString(R.string.clear_by_sliding))
        if (offersUndo) announceForAccessibility(context.getString(R.string.undo_by_sliding))
    }

    private fun aimSlide() {
        val popup = keyPopup ?: return
        val clear = offersClear && raised > dp(if (clearArmed) slideReach.keep else slideReach.arm)
        val undo = offersUndo && -raised > dp(if (undoArmed) slideReach.keep else slideReach.arm)
        if (clear == clearArmed && undo == undoArmed) return
        clearArmed = clear
        undoArmed = undo
        popup.armSlide(clear, undo)
        if (clear) mainHandler.post { if (clearArmed) listener?.onClearArmed(true) }
        if (!clear) listener?.onClearArmed(false)
        if (!clear && !undo) return
        slidUp = true
        mainHandler.removeCallbacks(repeatRunnable)
        InputFeedbacks.haptic(this, true)
        val spoken = if (clear) R.string.clear_on_release else R.string.undo_on_release
        announceForAccessibility(context.getString(spoken))
    }

    private fun withdrawClear() {
        clearArmed = false
        undoArmed = false
        keyPopup?.dismissClear()
    }

    private fun openRuler(from: Float, held: Boolean): Boolean {
        if (eraseAsked) return false
        eraseAsked = true
        val key = pressedKey ?: return false
        val own = pressedRect ?: return false
        val row = keysBeside(key, own) ?: return false
        val stops = listener?.eraseBegins() ?: return false
        mainHandler.removeCallbacks(repeatRunnable)
        ruler.open(row, own, stops, from, SystemClock.uptimeMillis())
        keyPopup?.dismissPreview()
        swiped = true
        InputFeedbacks.haptic(this, held)
        announceForAccessibility(context.getString(R.string.erase_sliding))
        invalidate()
        return true
    }

    private fun keysBeside(key: KeyboardLayouts.Key, own: RectF): RectF? {
        val row = keyRects.getOrNull(rows.indexOfFirst { key in it }) ?: return null
        val alike = row.map { faceRect(it, RectF()) }
            .filter { abs(it.top - own.top) < 1f && abs(it.height() - own.height()) < 1f }
        val left = minOf(own.left - own.width(), alike.minOf { it.left })
        return RectF(left, own.top, own.right, own.bottom + dp(SHADOW_DP))
    }

    private fun slideRuler(x: Float, across: Float, along: Float): Boolean {
        if (!ruler.open && !repeating && !slidUp && ruler.wants(across, along) && openRuler(downX, held = false)) {
            brushedAt = SystemClock.uptimeMillis()
        }
        if (!ruler.open) return false
        if (clearShowing && raised > abs(across)) {
            if (slidPastKeep()) closeRuler(cancelled = true)
            return false
        }
        ruler.moveTo(x)
        if (!ruler.untouched || -across > dp(SLIDE_OPEN_DP)) withdrawClear()
        invalidate()
        return true
    }

    private fun closeRuler(cancelled: Boolean): Boolean {
        if (!ruler.open) return false
        ruler.close(SystemClock.uptimeMillis())
        listener?.eraseEnds(cancelled)
        return true
    }

    private inner class RulerHost : EraseRuler.Host {
        override fun eraseTo(count: Int): Boolean = listener?.eraseTo(count) == true

        override fun eraseMoved() {
            invalidate()
            tickCursor()
        }
    }

    private fun drawRuler(canvas: Canvas, now: Long) {
        if (!ruler.visible) return
        val moving = ruler.moving(now, ValueAnimator.areAnimatorsEnabled())
        val behind = ColorUtils.compositeColors(ThemeManager.keyboardPalette(context).keyboardColor, Color.WHITE)
        val track = ColorUtils.compositeColors(colorFn, behind)
        val colours = EraseRuler.Colours(track, colorFnText, colorAction, colorOnAction)
        ruler.draw(canvas, paint, keyRadiusPx, colours, iconDelete, if (moving) now else Long.MAX_VALUE / 2)
        if (moving) postInvalidateOnAnimation()
    }

    private fun slidePad(x: Float, y: Float) {
        if (listener?.canCancelHold() == true) return
        val now = SystemClock.uptimeMillis()
        val dp = dp(1f)
        if (!cursorPad.open) {
            if (listener?.movesCursor() != true) {
                if (abs(x - downX) > dp(IDLE_SPACE_SLIDE_DP)) swiped = true
                return
            }
            if (!cursorPad.start(downX / dp, downY / dp, x / dp, y / dp, now)) return
            padOpened()
        }
        cursorPad.move(x / dp, y / dp, now)
    }

    private fun holdOpensPad(): Boolean =
        spaceSwipeCursor && listener?.holdsSpace() == true && listener?.canCancelHold() != true

    private fun openPad() {
        cursorPad.open(fingerX / dp(1f), fingerY / dp(1f), SystemClock.uptimeMillis(), held = true)
        padOpened()
    }

    private fun padOpened() {
        mainHandler.removeCallbacks(longPressRunnable)
        keyPopup?.dismissPreview()
        listener?.onCursorPad(true)
        invalidate()
    }

    private fun closePad() {
        if (!cursorPad.open) return
        cursorPad.close(SystemClock.uptimeMillis())
        listener?.onCursorPad(false)
        invalidate()
    }

    private inner class PadHost : CursorPad.Host {
        override fun stride(): CursorStride = listener?.cursorStride() ?: CursorStride(Float.MAX_VALUE)

        override fun step(direction: Int): Boolean {
            val key = pressedKey ?: return false
            listener?.onKey(key, direction)
            val moved = listener?.cursorMoved() != false
            if (moved || direction == KeyboardLayouts.ACTION_SWIPE_LEFT ||
                direction == KeyboardLayouts.ACTION_SWIPE_RIGHT
            ) {
                swiped = true
            }
            if (moved) tickCursor()
            return moved
        }
    }

    private fun tickCursor() {
        val now = SystemClock.uptimeMillis()
        if (now < cursorQuietUntil) return
        cursorQuietUntil = now + InputFeedbacks.cursorTick(this) + CURSOR_QUIET_MS
    }

    private fun release(interrupted: Boolean = false) {
        if (pointer == NO_POINTER) return
        pointer = NO_POINTER
        val movedCursor = cursorPad.open && !cursorPad.brushed(SystemClock.uptimeMillis()) &&
            (longPressFired || !interrupted)
        closePad()
        strays.committed()
        mainHandler.removeCallbacks(longPressRunnable)
        mainHandler.removeCallbacks(repeatRunnable)
        val key = pressedKey
        val swipe = swipeAction
        val longPress = longPressFired
        val wasRepeating = repeating
        val abandoned = cancelSlide.finish()
        val windowed = clearShowing
        val clears = clearArmed && windowed
        val undoes = undoArmed && windowed
        withdrawClear()
        if (!clears) listener?.onClearArmed(false)
        val brushed = brushed
        val erased = closeRuler(cancelled = brushed) && !brushed
        key?.let {
            skin?.release(it, SystemClock.uptimeMillis())
            letSlideGo(it, typed = false)
        }
        pressedKey = null
        pressedRect = null
        repeating = false
        invalidate()
        val popup = keyPopup
        if (popup != null && popup.isAltShowing) {
            val alt = popup.commitAlt()
            val chosen = alternatives
            if (alt != null && chosen != null) {
                type(chosen, alt)
            }
            return
        }
        popup?.releasePreview()
        val listener = listener
        if (key == null || listener == null) return
        if (clears) {
            InputFeedbacks.haptic(this, true)
            return clear(listener, clearsSpelling)
        }
        if (undoes) return undo()
        if (wasRepeating || slidUp || windowed || erased) return
        if (key.action == KeyAction.Delete && -raised > dp(SlideReach.SLID.arm)) return
        if (longPress) {
            val taken = listener.onHoldReleased(key, abandoned || movedCursor) || abandoned || movedCursor
            if (!taken && !swiped) listener.onKey(key, KeyboardLayouts.ACTION_TAP)
            return
        }
        if ((swiped || movedCursor) && key.action == KeyAction.Space) return
        val tapsWhenInterrupted = key.action is KeyAction.Letter || key.action == KeyAction.Shift
        if (!brushed && swiped && swipe != -1 && !(interrupted && tapsWhenInterrupted)) {
            if (cutsSpelling(key) && swipe == symbolSwipe()) {
                letSlideGo(key, typed = true)
                return cutSpelling(listener)
            }
            val factory = SwipeSymbols.symbolFor(key, swipe, symbolSwipe())
            if (factory != null) letSlideGo(key, typed = true)
            if (factory == null || !typeSwipeSymbol(listener, key, swipe, factory)) {
                listener.onKey(acting(key, swipe), swipe)
            }
        } else if (interrupted || !shiftStoppedShort(key)) {
            landing?.let(listener::onLanding)
            listener.onKey(acting(key), KeyboardLayouts.ACTION_TAP)
        }
    }

    private fun shiftStoppedShort(key: KeyboardLayouts.Key): Boolean {
        if (key.action != KeyAction.Shift || !turnsIntoSymbol(key)) return false
        return (fingerY - downY) / dp(1f) * slideDirection >= symbolReach(key.action).backDp
    }

    private val brushed: Boolean
        get() = ruler.open && ruler.reached < dp(CLEAR_SLIDE_DP) && SystemClock.uptimeMillis() - brushedAt < BRUSH_MS

    private fun cancelPress() {
        pointer = NO_POINTER
        closePad()
        mainHandler.removeCallbacks(longPressRunnable)
        mainHandler.removeCallbacks(repeatRunnable)
        if (longPressFired) pressedKey?.let { listener?.onHoldReleased(it, true) }
        longPressFired = false
        pressedKey?.let {
            skin?.release(it, SystemClock.uptimeMillis())
            letSlideGo(it, typed = false)
        }
        pressedKey = null
        pressedRect = null
        repeating = false
        withdrawClear()
        closeRuler(cancelled = true)
        keyPopup?.dismissAlt()
        keyPopup?.dismissPreview()
        invalidate()
    }

    private fun typeSwipeSymbol(listener: Listener, key: KeyboardLayouts.Key, swipe: Int, factory: String): Boolean {
        val letter = (key.action as? KeyAction.Letter ?: return false).char.toString()
        val output = swipeTable.output(letter, factory, chinesePunctuation, fullWidth)
        val typed = when (output) {
            SwipeOutput.Nothing -> return !composingChinese
            is SwipeOutput.Punctuation -> KeyAction.Punctuation(output.ascii)
            is SwipeOutput.Literal -> KeyAction.Literal(output.text)
        }
        val sent = if (composingChinese) KeyAction.Swiped(key, swipe, typed) else typed
        listener.onKey(KeyboardLayouts.Key("", "", sent, 1f, false), KeyboardLayouts.ACTION_TAP)
        listener.onSymbolSwiped()
        return true
    }

    fun setMarkFaces(faces: Map<Char, String>, literalField: Boolean) {
        markFaces = faces
        this.literalField = literalField
        spoken.changed()
        invalidate()
    }

    fun markFace(mark: Char): String? = markFaces[mark]

    val showsChineseMarks: Boolean get() = markFace('.')?.let { it == ChineseMarks.face(".") } ?: cornersChinese

    private val cornersChinese: Boolean get() = chinesePunctuation && !literalField

    fun bubbleFace(mark: Char): String = if (showsChineseMarks) {
        PunctuationMarks.face(mark, true)
    } else {
        SwipeTable.shown(mark.toString(), false, fullWidth)
    }

    private fun typedForm(symbol: String): String = SwipeTable.shown(symbol, cornersChinese, fullWidth)

    private fun hint(key: KeyboardLayouts.Key): String {
        if (key.action != KeyAction.Digit('1') || markFaces.isEmpty()) return key.subLabel
        return NINE_ONE_MARKS.map { markFaces.getValue(it) }.joinToString("")
    }

    private fun printed(key: KeyboardLayouts.Key): String {
        if (key.action == KeyAction.SymbolLock) return context.getString(R.string.key_face_lock)
        if (key.action == KeyAction.ModeLetters && layout.operatorColumn) {
            return context.getString(R.string.key_face_back)
        }
        if (key.action == KeyAction.Separator && !composingChinese) return bubbleFace('\'')
        val mark = (key.action as? KeyAction.Punctuation)?.ascii
        val marking = layout.marksOnEveryKey || mark == ',' || mark == '.' || (mark == ';' && !composingChinese)
        return mark?.takeIf { marking }?.let(::markFace) ?: key.label
    }

    private fun cornerSymbol(key: KeyboardLayouts.Key): String {
        if (cutsSpelling(key)) return SPELLING_CUT
        val action = key.action as? KeyAction.Letter ?: return hint(key)
        return swipeTable.face(action.char.toString(), key.subLabel, cornersChinese, fullWidth)
    }

    private fun symbolSwipe(): Int? = when (swipeSymbolDirection) {
        SettingsStore.SWIPE_SYMBOL_DOWN -> KeyboardLayouts.ACTION_SWIPE_DOWN
        SettingsStore.SWIPE_SYMBOL_NONE -> null
        else -> KeyboardLayouts.ACTION_SWIPE_UP
    }

    private fun shiftSwipe(): Int? = when (symbolSwipe()) {
        null -> null
        KeyboardLayouts.ACTION_SWIPE_DOWN -> KeyboardLayouts.ACTION_SWIPE_UP
        else -> KeyboardLayouts.ACTION_SWIPE_DOWN
    }

    private fun displayLabel(key: KeyboardLayouts.Key): String {
        if (key.action == KeyAction.Space) return languageLabel
        if (namesLanguage(key)) return languageBadge
        return if (shiftActive) shifted(key.action, printed(key)) else printed(key)
    }

    private fun previewLabel(key: KeyboardLayouts.Key): String =
        if (capitalised(key.action)) shifted(key.action, displayLabel(key)) else displayLabel(key)

    private fun shifted(action: KeyAction, label: String): String = when {
        action is KeyAction.Letter -> label.uppercase(Locale.ROOT)
        action is KeyAction.Group && (lettersUpper || shiftCapitalisesGroups) -> label.uppercase(Locale.ROOT)
        action is KeyAction.Kana && action.tap.code >= ASCII_END -> action.held.toString()
        else -> label
    }

    private val shiftCapitalisesGroups: Boolean
        get() = shiftActive && letterCase == LetterKeyCase.UPPER_IN_CHINESE

    private fun marksBesideLanguage(): Boolean = rows.lastOrNull()?.any { it.action is KeyAction.Punctuation } == true

    private fun namesLanguage(key: KeyboardLayouts.Key): Boolean =
        key.action == KeyAction.Language && (key.icon == "globe" || key.label == "中/英")

    private fun soundEffectFor(key: KeyboardLayouts.Key): SoundEffect {
        if (key.action == KeyAction.Space) return SoundEffect.SPACE_BAR
        if (key.action == KeyAction.Delete) return SoundEffect.DELETE
        if (key.action == KeyAction.Enter) return SoundEffect.RETURN
        return SoundEffect.STANDARD
    }

    private fun popsPreview(key: KeyboardLayouts.Key): Boolean = layout.bubbles && printsSymbol(key.action)

    private fun printsSymbol(action: KeyAction): Boolean =
        action is KeyAction.Letter || action is KeyAction.Digit || action is KeyAction.Punctuation ||
            action is KeyAction.Zhuyin || action is KeyAction.Kana || action is KeyAction.Code ||
            action is KeyAction.Direct || action is KeyAction.Group || action is KeyAction.Literal

    private fun typesText(action: KeyAction): Boolean = when (action) {
        KeyAction.Delete, KeyAction.Enter, KeyAction.Language, KeyAction.Symbols, KeyAction.ModeLetters,
        KeyAction.NumberPage, KeyAction.NumberGrid, KeyAction.SymbolLock, KeyAction.Retype,
        KeyAction.PanelSearch -> false

        KeyAction.Shift -> shiftSeparates

        else -> true
    }

    fun faceOnScreen(action: KeyAction): RectF? {
        val face = rows.flatten().firstOrNull { it.action == action }?.let(::findRect) ?: return null
        val at = IntArray(2).also(::getLocationOnScreen)
        return face.apply { offset(at[0].toFloat(), at[1].toFloat()) }
    }

    private fun findRect(key: KeyboardLayouts.Key): RectF? {
        for (r in rows.indices) {
            for (c in rows[r].indices) {
                if (rows[r][c] === key) {
                    val out = RectF()
                    faceRect(keyRects[r][c], out)
                    return out
                }
            }
        }
        return null
    }

    private fun overlayRect(popup: KeyPopup, rect: RectF): RectF {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val out = RectF()
        out.left = popup.toOverlayX(loc[0] + rect.left)
        out.top = popup.toOverlayY(loc[1] + rect.top)
        out.right = popup.toOverlayX(loc[0] + rect.right)
        out.bottom = popup.toOverlayY(loc[1] + rect.bottom)
        return out
    }

    private fun keyAt(x: Float, y: Float): KeyboardLayouts.Key? {
        if (x < width * leadingFraction && y < columnReach) return null
        val faces = keyRects.map { row -> row.map { appearanceRect(it, RectF()) } }
        val resting = keyNearest(faces, x, y)?.let { rows[it.row][it.column] }
        if (!typedWithin(FAST_TYPING_MS)) return resting
        val claimed = letterClaiming(faces, rows.map { row -> row.map(::isLetter) }, x, y)
        return claimed?.let { rows[it.row][it.column] } ?: resting
    }

    private fun isLetter(key: KeyboardLayouts.Key): Boolean = key.action is KeyAction.Letter

    private fun typedWithin(millis: Long): Boolean {
        val last = lastLetterAt ?: return false
        return !fingerRestingAbove && SystemClock.uptimeMillis() - last < millis
    }

    fun reachAbove(typedWithinMillis: Long = FAST_TYPING_MS): Float {
        if (!typedWithin(typedWithinMillis)) return 0f
        val first = keyRects.firstOrNull()?.firstOrNull() ?: return 0f
        return appearanceRect(first, RectF()).height() * FIRST_ROW_CLAIM
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    private fun letterSp(value: Float): Float = sp(value * letterScale)

    private fun labelSp(value: Float): Float = sp(value * labelScale)

    private fun keepWithin(face: RectF, label: String) {
        if (!asDesigned) textPaint.textSize *= fitting(face, label)
    }

    private fun typesLetters(action: KeyAction): Boolean =
        action is KeyAction.Letter || action is KeyAction.Group || action is KeyAction.Kana

    @Suppress("DEPRECATION")
    private fun sp(value: Float): Float = with(resources.displayMetrics) {
        value * minOf(scaledDensity, density * KEY_FACE_MAX_FONT_SCALE)
    }

    companion object {
        private const val LETTER_SP = 26f
        private const val SPELLING_CUT = "'"
        private val CUT_AS_TEXT = KeyboardLayouts.Key("", "", KeyAction.Direct(SPELLING_CUT.single()), 1f, false)
        private const val CORNER_INSET_DP = 5f
        private const val CORNER_BASELINE_DP = 14.5f
        private const val CORNER_TOP_DP = 6.5f
        private const val ICON_HALF_DP = 12f
        private const val FACE_PADDING_DP = 3f
        private const val HINTED_LETTER_SP = 22f
        private const val HINT_SP = 10f
        private const val LETTER_GROUP_SP = 18f
        private const val STACK_PADDING_DP = 4f
        private const val MOOD_GROUP_DP = 32f
        private const val PAIR_HEIGHT_DP = 20f
        private const val SPACE_NAME_SP = 13f
        private const val SPACE_MIC_DP = 15f
        private const val SPACE_MIC_GAP_DP = 4f
        private const val SPACE_INSET_DP = 6f
        private const val MIC_GLYPH_MIDDLE = 11.5f / 24f
        private const val SPACE_MIC_ALPHA = 0xA6
        private const val MARK_SP = 24f
        private const val LOW_MARK_SP = 18f
        private const val BRUSH_MS = 350L
        private const val CLEAR_SLIDE_DP = 40f
        private val COMMA_TOOLS = linkedMapOf(
            ToolbarTool.ONE_HANDED to R.drawable.ic_tool_one_handed_off,
            ToolbarTool.EMOJI to R.drawable.ic_material_mood,
            ToolbarTool.SETTINGS to R.drawable.ic_material_settings
        )
        private const val LOW_MARKS = "，。、"
        private const val ASCII_END = 128
        private const val NINE_ONE_MARKS = ",.?!"
        const val REPEAT_INTERVAL_MS = 50L
        const val CURSOR_QUIET_MS = 50L
        private const val NO_POINTER = -1
        private const val KEY_FACE_MAX_FONT_SCALE = 1.1f
        private const val FAST_TYPING_MS = 400L
        private const val SLOW_REPEAT_INTERVAL_MS = 150L
        private const val SLOW_REPEATS = 6
        private const val BOTTOM_INSET_DP = 5f
        private const val SHADOW_DP = 1.7f
        private const val FACE_GROWTH_DP = 2f
        private const val BORDER_ALPHA = 0x47
        private const val BORDER_CONTRAST = 1.4
        private const val OPAQUE = 255
        private const val LANDSCAPE_ROW_GAP_DP = 4f
        private const val TIGHTEST_GAP_DP = 1f
        private const val WIDEST_INSET_SHARE = 0.15f
        private const val SUB_LABEL_BASELINE_DP = 16f
        private const val POPUP_SLOP_DP = 8f
        private const val TALL_LAYOUT_ROWS = 5
        internal const val LANDSCAPE_SHARE = 0.42f
        private const val LANDSCAPE_SHARE_TALL = 0.5f
    }
}
