/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.input.InputFeedbacks
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.LiftSpace
import app.msime.android.keyboard.PreeditChip
import app.msime.android.keyboard.SoundEffect
import app.msime.android.keyboard.SwipeTable
import app.msime.android.panels.ToolbarView
import app.msime.android.panels.toolbarMicrophone
import app.msime.android.settings.PreviewSettingsContext
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import app.msime.android.settings.VoiceSettings
import app.msime.android.settings.read
import app.msime.android.settings.ui.SettingsPreview
import app.msime.android.skin.Look
import app.msime.android.skin.SkinPreviewContext
import app.msime.android.theme.Ui
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val SCREEN_SHARE = 1f / 3
private const val ROOM_SHARE = 0.5f
private const val SMALLEST_DP = 96f
private const val INSET_DP = 10f
private const val CORNER_VALUES = 8

class KeyboardPreview(context: Context, attrs: AttributeSet?) :
    ViewGroup(context, attrs),
    SettingsPreview {
    private class Drawn(val root: View, val settings: SettingsStore, val chrome: KeyboardChrome)

    private val pending = HashMap<String, Any>()
    private var style = false
    private var drawn: Drawn? = null
    private var reserved = 0
    private val inset = Ui.dp(context, INSET_DP)
    private var corner = 0f
    private val shown = RectF()
    private val outline = Path()
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = Ui.dp(context, 1f).toFloat()
        color = Ui.attrColor(context, com.google.android.material.R.attr.colorOutlineVariant)
    }

    init {
        contentDescription = context.getString(R.string.keyboard_preview)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    override fun show(pending: Map<String, Int>) = redraw(pending)

    override fun showStyle(values: Map<String, Any>) {
        style = true
        redraw(values)
    }

    private fun redraw(values: Map<String, Any>) {
        pending.clear()
        pending.putAll(values)
        val current = drawn ?: build().also { drawn = it }
        restyle(current)
        requestLayout()
    }

    override fun reserve(tallest: Map<String, Int>) {
        show(tallest)
        val root = drawn?.root ?: return
        root.measure(
            MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        reserved = root.measuredHeight
    }

    override fun automaticHeightPercent(): Int =
        automaticHeightPercent(resources, SettingsStore(context).keyboardType())

    override fun tryOut(key: String, from: View) {
        InputFeedbacks.init(context)
        val settings = SettingsStore(context)
        when (key) {
            SettingKeys.AndroidSoundVolume.KEY -> InputFeedbacks.sound(context, SoundEffect.STANDARD)
            SettingKeys.AndroidVibrateMs.KEY -> InputFeedbacks.haptic(from, false)
            SettingKeys.AndroidVibrateLongMs.KEY -> InputFeedbacks.haptic(from, true)
            SettingKeys.AndroidVibrateAmplitude.KEY -> InputFeedbacks.haptic(from, settings.vibrateMs() == 0)
        }
    }

    override fun showSkin(dark: Boolean, selected: Look.Design?) {
        if (drawn == null) drawn = build(dark, selected)
        show(emptyMap())
    }

    private fun build(dark: Boolean? = null, selected: Look.Design? = null): Drawn {
        val configuration = Configuration(resources.configuration)
        val system = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        configuration.uiMode = configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv() or system
        val readOnly = PreviewSettingsContext(context.createConfigurationContext(configuration), pending, dark)
        val source = if (dark == null) readOnly else SkinPreviewContext(readOnly, selected)
        val themed = ContextThemeWrapper(source, R.style.Theme_Msime)
        val root = LayoutInflater.from(themed).inflate(R.layout.ime_input, this, false)
        root.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(root)
        val settings = SettingsStore(themed)
        val chrome = KeyboardChrome(settings, { error("the preview has no engine") }, NoHost, { true })
        chrome.attach(root)
        return Drawn(root, settings, chrome)
    }

    private fun restyle(current: Drawn) {
        val root = current.root
        val settings = current.settings
        val keyboard: KeyboardView = root.findViewById(R.id.keyboard_view)
        val candidates: CandidateView = root.findViewById(R.id.candidate_view)
        val chip: PreeditChip = root.findViewById(R.id.preedit_chip)
        keyboard.refreshColors()
        candidates.refreshColors()
        chip.refreshColors()
        keyboard.setLayout(layoutFor(false, MsimeEngine.MODE_CHINESE, settings.keyboardType(), false))
        keyboard.showLanguage(MsimeEngine.MODE_CHINESE, spaceName(MsimeEngine.MODE_CHINESE, settings))
        current.chrome.apply()
        swipeSymbols(settings, keyboard)
        SkinSurfaces().apply(root, null)
        val voice = VoiceSettings(settings).let { it.enabled || it.undecided }
        keyboard.talksOnSpace = voice
        val toolbar: ToolbarView = root.findViewById(R.id.toolbar)
        if (style) {
            idle(settings, toolbar, candidates, voice)
        } else {
            toolbar.visibility = GONE
            sample(settings, chip, candidates)
        }
        evenOutTheEdge(root, keyboard)
    }

    private fun evenOutTheEdge(root: View, keyboard: KeyboardView) {
        root.measure(
            MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val edge = keyboard.edge ?: return
        val lacking = (edge.side - edge.below) / resources.displayMetrics.density
        root.findViewById<LiftSpace>(R.id.lift_space).liftDp += maxOf(0, lacking.roundToInt())
        corner = edge.keyRadius + edge.side
    }

    private fun idle(settings: SettingsStore, toolbar: ToolbarView, candidates: CandidateView, voice: Boolean) {
        candidates.visibility = INVISIBLE
        toolbar.microphone(toolbarMicrophone(toolbar.context).takeIf { voice && settings.voiceKeyOnToolbar() })
    }

    private fun swipeSymbols(settings: SettingsStore, keyboard: KeyboardView) {
        val customised = settings.keyboardType() == SettingsStore.KEYBOARD_26
        val table = if (customised) ToolbarSettings(settings).pinyinSwipeSymbols() else emptyMap()
        keyboard.setSwipeSymbols(
            SwipeTable(table),
            settings.showsChinesePunctuation(),
            settings.read(SettingKeys.AndroidFullWidth)
        )
    }

    private fun sample(settings: SettingsStore, chip: PreeditChip, candidates: CandidateView) {
        val spelling = resources.getString(R.string.keyboard_preview_spelling)
        val label = PreeditStyle.read(settings).label(MsimeEngine.MODE_CHINESE, spelling.replace("'", ""), spelling)
        chip.setText(label)
        chip.visibility = if (label == null) GONE else VISIBLE
        val words = resources.getStringArray(R.array.keyboard_preview_candidates)
        candidates.setCandidates(
            spelling,
            words.mapIndexed { index, word -> MsimeEngine.Candidate(word, "", "preview", index) }
        )
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val root = drawn?.root ?: return setMeasuredDimension(width, 0)
        val screen = resources.displayMetrics
        root.measure(
            MeasureSpec.makeMeasureSpec(screen.widthPixels, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        )
        val tallest = if (reserved > 0) reserved else root.measuredHeight
        val wanted = ceil(tallest * widestScale(width, root)).toInt() + 2 * inset
        if (style) return setMeasuredDimension(width, wanted)
        val room = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
            screen.heightPixels
        } else {
            MeasureSpec.getSize(heightMeasureSpec)
        }
        val allowed = minOf(screen.heightPixels * SCREEN_SHARE, room * ROOM_SHARE).toInt()
        val folded = allowed < SMALLEST_DP * screen.density
        setMeasuredDimension(width, if (folded) 0 else minOf(allowed, wanted))
    }

    private fun widestScale(width: Int, root: View): Float =
        minOf(1f, (width - 2 * inset).toFloat() / root.measuredWidth)

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val root = drawn?.root ?: return
        val natural = root.measuredHeight
        root.layout(0, 0, root.measuredWidth, natural)
        val tallestFitting = (height - 2 * inset).coerceAtLeast(0).toFloat() / natural.coerceAtLeast(1)
        val scale = minOf(widestScale(width, root), tallestFitting)
        root.pivotX = 0f
        root.pivotY = 0f
        root.scaleX = scale
        root.scaleY = scale
        root.translationX = (width - root.measuredWidth * scale) / 2f
        root.translationY = (height - natural * scale) / 2f
        val above: View = root.findViewById(R.id.spelling_row)
        shown.set(0f, above.height * scale, root.measuredWidth * scale, natural * scale)
        shown.offset(root.translationX, root.translationY)
        traceOutline(root.findViewById(R.id.preedit_chip), scale)
    }

    private fun traceOutline(label: View, scale: Float) {
        outline.rewind()
        val radii = FloatArray(CORNER_VALUES) { corner * scale }
        if (label.visibility == GONE) {
            outline.addRoundRect(shown, radii, Path.Direction.CW)
            return
        }
        radii.fill(0f, 0, 2)
        outline.addRoundRect(shown, radii, Path.Direction.CW)
        val tab = RectF(shown.left, shown.top - label.height * scale, shown.left + label.width * scale, shown.top)
        val round = PreeditChip.CORNER_DP * resources.displayMetrics.density * scale
        val tabOutline = Path().apply {
            addRoundRect(tab, floatArrayOf(0f, 0f, round, round, 0f, 0f, 0f, 0f), Path.Direction.CW)
        }
        outline.op(tabOutline, Path.Op.UNION)
    }

    override fun dispatchDraw(canvas: Canvas) {
        if (shown.isEmpty) return
        val saved = canvas.save()
        canvas.clipPath(outline)
        super.dispatchDraw(canvas)
        canvas.restoreToCount(saved)
        canvas.drawPath(outline, edge)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean = true

    override fun onInterceptHoverEvent(event: MotionEvent): Boolean = true

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    private object NoHost : KeyboardChrome.Host {
        override fun ready() = false

        override fun refresh() = Unit

        override fun toolbarBuilt(toolbar: ViewGroup) = Unit

        override fun openMenu() = Unit

        override fun openSettings() = Unit

        override fun openDictionary() = Unit

        override fun openClipboard() = Unit

        override fun openEmoji() = Unit

        override fun openSymbols() = Unit

        override fun openKeyboardSwitcher() = Unit

        override fun restyle() = Unit

        override fun closePanels() = Unit

        override fun hideKeyboard() = Unit
    }
}
