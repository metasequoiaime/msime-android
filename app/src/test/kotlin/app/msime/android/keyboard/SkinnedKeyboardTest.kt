/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import androidx.core.content.ContextCompat
import app.msime.android.R
import app.msime.android.core.MenuPanel
import app.msime.android.core.MsimeEngine
import app.msime.android.ime.SkinSurfaces
import app.msime.android.panels.ToolStates
import app.msime.android.panels.ToolbarEditorView
import app.msime.android.panels.ToolbarOrder
import app.msime.android.panels.ToolbarRules
import app.msime.android.panels.ToolbarTool
import app.msime.android.panels.ToolbarView
import app.msime.android.panels.VoiceCardView
import app.msime.android.panels.VoicePanelView
import app.msime.android.skin.KeyMaterial
import app.msime.android.skin.KeyShape
import app.msime.android.skin.Look
import app.msime.android.skin.SkinChoice
import app.msime.android.skin.SkinDesign
import app.msime.android.skin.SkinLibrary
import app.msime.android.skin.SkinPhoto
import app.msime.android.skin.paint.Backdrop
import app.msime.android.skin.paint.SurfaceWindow
import app.msime.android.theme.ThemeManager
import java.time.Duration
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SkinnedKeyboardTest {
    private val context get() = RuntimeEnvironment.getApplication()

    private val design = SkinDesign(
        background = 0x000000,
        keyBackground = 0xFF0000,
        keyForeground = 0xFF0000,
        accent = 0x00FF00,
        actionBackground = 0x0000FF,
        keyShape = KeyShape.CAPSULE
    )

    private fun choose(design: SkinDesign) {
        val id = checkNotNull(SkinLibrary.of(context).save("测试", design))
        SkinChoice.of(context).choose(false, Look.Design(id, design))
    }

    private fun keyboard() = KeyboardView(context).apply {
        setLayout(KeyboardLayout.QWERTY)
        measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private class Recording : Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
        val calls = mutableListOf<String>()
        val bitmaps = mutableListOf<Pair<Float, Float>>()
        val drops = mutableListOf<Float>()
        val boxes = mutableListOf<RectF>()

        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            boxes.add(RectF(rect))
            calls.add("round $rect $rx ${paint.color}")
        }

        override fun drawRoundRect(l: Float, t: Float, r: Float, b: Float, rx: Float, ry: Float, paint: Paint) {
            calls.add("round $l $t $r $b $rx ${paint.color}")
        }

        override fun drawRect(l: Float, t: Float, r: Float, b: Float, paint: Paint) {
            calls.add("rect $l $t $r $b ${paint.color}")
        }

        override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
            bitmaps.add(left to top)
            calls.add("bitmap $left $top")
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            calls.add("text $text $x $y ${paint.color} ${paint.textSize}")
        }

        override fun translate(dx: Float, dy: Float) {
            drops.add(dy)
        }
    }

    private fun KeyboardView.drawn(): Recording = Recording().also { draw(it) }

    private fun KeyboardView.cells(): List<Pair<KeyboardLayouts.Key, RectF>> {
        fun field(name: String): Any? = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(this)
        val rows = (field("rows") as List<*>).flatMap { it as List<*> }
        val rects = (field("keyRects") as List<*>).flatMap { it as List<*> }
        return rows.zip(rects) { key, rect -> key as KeyboardLayouts.Key to rect as RectF }
    }

    private fun KeyboardView.cornerMark(symbol: String): PointF {
        var found = PointF()
        draw(object : Canvas(Bitmap.createBitmap(411, height, Bitmap.Config.ARGB_8888)) {
            private val kept = ArrayDeque(listOf(Matrix()))

            override fun save(): Int = super.save().also { kept.addLast(Matrix(kept.last())) }

            override fun restoreToCount(count: Int) {
                while (kept.size > count) kept.removeLast()
                super.restoreToCount(count)
            }

            override fun translate(dx: Float, dy: Float) {
                kept.last().preTranslate(dx, dy)
            }

            override fun scale(sx: Float, sy: Float) {
                kept.last().preScale(sx, sy)
            }

            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                if (text != symbol) return
                val ink = Rect().also { paint.getTextBounds(text, 0, text.length, it) }
                val centre = floatArrayOf(x - paint.measureText(text) / 2f + ink.exactCenterX(), y + ink.exactCenterY())
                kept.last().mapPoints(centre)
                found = PointF(centre[0], centre[1])
            }
        })
        return found
    }

    @Test
    @Config(shadows = [InkOfItsOwnWidth::class])
    fun aSlideStartsFromWhereAThickBorderMovesTheCorner() {
        choose(design)
        val unmoved = keyboard().cornerMark("2")
        choose(design.copy(borderWidth = 4.0))
        val keys = keyboard()
        val printed = keys.cornerMark("2")
        assertTrue("$unmoved $printed", printed.x <= unmoved.x - 1f)
        val cell = keys.cell("w")
        fun touch(action: Int, down: Float) {
            val now = SystemClock.uptimeMillis()
            keys.onTouchEvent(MotionEvent.obtain(0, now, action, cell.centerX(), cell.top + 10f + down, 0))
        }
        touch(MotionEvent.ACTION_DOWN, 0f)
        ShadowSystemClock.advanceBy(Duration.ofMillis(500))
        val pressed = keys.cornerMark("2")
        touch(MotionEvent.ACTION_MOVE, 10.2f)
        repeat(20) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(8))
            keys.drawn()
        }
        val started = keys.cornerMark("2")
        assertTrue("$printed $pressed $started", abs(started.x - pressed.x) < 0.5f && abs(started.y - pressed.y) < 0.5f)
    }

    private fun KeyboardView.cell(label: String) = cells().first { it.first.label == label }.second

    @Test
    fun aChosenDesignDrawsOneFaceImagePerKeyOverTheKeyCells() {
        choose(design)
        val keys = keyboard()
        val drawn = keys.drawn()
        val q = keys.cell("q")

        assertEquals(keys.cells().size, drawn.bitmaps.size)
        assertTrue(
            drawn.bitmaps.any { (left, top) ->
                left in q.left - 2f..q.left + 2f && top in q.top - 2f..q.top + 2f
            }
        )
        assertTrue(drawn.calls.none { it.startsWith("round") })
    }

    @Test
    fun withoutADesignTheKeyboardThemeDrawsAsBefore() {
        val before = keyboard().drawn().calls
        choose(design)
        assertNotEquals(before, keyboard().drawn().calls)
        SkinChoice.of(context).choose(false, Look.Theme(ThemeManager.KB_THEME_AUTO))

        assertEquals(before, keyboard().drawn().calls)
    }

    @Test
    fun aKeyIsStillHitAnywhereInItsCell() {
        choose(design)
        val keys = keyboard()
        val typed = mutableListOf<KeyAction>()
        keys.setListener(object : KeyboardView.Listener {
            override fun onKey(key: KeyboardLayouts.Key, action: Int) {
                typed.add(key.action)
            }

            override fun onHeightChanged() = Unit
        })
        val q = keys.cell("q")

        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(0, 0, action, q.left + 0.5f, q.top + 0.5f, 0)
            keys.onTouchEvent(event)
            event.recycle()
        }

        assertEquals(listOf<KeyAction>(KeyAction.Letter('q')), typed)
    }

    @Test
    fun aHeldKeySinks() {
        choose(design)
        val keys = keyboard()
        val q = keys.cell("q")
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, q.centerX(), q.centerY(), 0)
        keys.onTouchEvent(event)
        event.recycle()
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))

        assertEquals(1, keys.drawn().drops.count { abs(it - 1f) < 0.001f })
    }

    @Test
    fun aReleasedThemePaintsItsOwnPanelBehindTheKeys() {
        val root = LayoutInflater.from(ContextThemeWrapper(context, R.style.Theme_Msime))
            .inflate(R.layout.ime_input, null)
        val column: View = root.findViewById(R.id.panel_root)
        val surfaces = SkinSurfaces()

        SkinChoice.of(context).choose(false, Look.Theme("paper"))
        surfaces.apply(root, null)
        assertEquals(0xFFE6E1D5.toInt(), (column.background as ColorDrawable).color)
        SkinChoice.of(context).choose(false, Look.Theme("nord_dark"))
        surfaces.apply(root, null)
        assertEquals(
            ThemeManager.keyboardPalette(context).keyboardColor,
            (column.background as ColorDrawable).color
        )
    }

    @Test
    fun theSurfacesBehindTheKeyboardFollowTheDesignAndComeBack() {
        val root = LayoutInflater.from(ContextThemeWrapper(context, R.style.Theme_Msime))
            .inflate(R.layout.ime_input, null)
        val column: View = root.findViewById(R.id.panel_root)
        val surfaces = SkinSurfaces()
        choose(design.copy(background = 0x123456))
        surfaces.apply(root, null)
        val frame: View = root.findViewById(R.id.one_handed_frame)
        assertTrue(frame.background is Backdrop)
        assertNull(column.background)

        SkinChoice.of(context).choose(false, null)
        surfaces.apply(root, null)
        assertEquals(
            ThemeManager.keyboardPalette(context).keyboardColor,
            (column.background as ColorDrawable).color
        )
    }

    @Test
    fun aTranslucentIconColourReplacesTheColourOfTheIcon() {
        choose(design)
        val tint = ThemeManager.keyboardPalette(context).icon
        val toolbar = ToolbarView(context)

        toolbar.show(listOf(ToolbarTool.EMOJI), tint, ToolStates())

        val button = toolbar.getChildAt(0) as ImageView
        assertEquals(PorterDuffColorFilter(tint, PorterDuff.Mode.SRC_IN), button.colorFilter)
    }

    @Test
    fun theHighlightedCandidateSitsOnAShortRoundedBlock() {
        choose(design)
        val strip = CandidateView(context)
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(46, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, 411, 46)
        strip.setCandidates("ni", listOf(MsimeEngine.Candidate("你", "", "x", 0)))
        strip.highlight(0)

        val drawn = Recording().also { strip.draw(it) }

        assertEquals(listOf(33f), drawn.boxes.map { it.height() })
    }

    @Test
    fun theStripIsSolidOnlyUnderTheCandidatesSoTheExpandCellShowsThePanel() {
        choose(design)
        val strip = CandidateView(context)
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(46, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, 411, 46)
        strip.setCandidates("ni", listOf(MsimeEngine.Candidate("你", "", "x", 0)))

        val drawn = Recording().also { strip.draw(it) }

        val bar = ThemeManager.keyboardPalette(context).barColor
        assertTrue("rect 0.0 0.0 364.0 46.0 $bar" in drawn.calls)
    }

    @Test
    fun theVoiceAndToolbarPanelsShowTheSurfaceOfTheKeyboard() {
        choose(design)

        assertTrue(VoicePanelView(context).background is SurfaceWindow)
        val editor = ToolbarEditorView(context)
        editor.show(ToolbarOrder.of(emptyList(), ToolbarRules(emptyList(), 5)))
        assertTrue(editor.background is SurfaceWindow)
    }

    @Test
    fun panelsPaintTheDesignAndTextTurnsMonospaced() {
        choose(design.copy(monospaced = true))

        assertNull(MenuPanel(context).background)
        assertTrue(VoiceCardView(context).background is SurfaceWindow)
        assertEquals(
            Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL),
            ThemeManager.keyboardTypeface(context, false)
        )
        assertEquals(0x99FF0000.toInt(), ThemeManager.keyboardPalette(context).icon)
    }

    @Test
    fun noHeightGapOrWidthTheSettingsAllowStopsASkinnedKeyboardDrawing() {
        val designs = KeyShape.values().zip(KeyMaterial.values()).map { (shape, material) ->
            SkinDesign(keyShape = shape, keyMaterial = material, cornerRadius = 20.0, borderWidth = 2.0)
        }
        val layouts = with(KeyboardLayout) {
            listOf(
                QWERTY, QWERTY_SEMICOLON, ROMAJI, JIS, NINE_KEY, ZHUYIN, DATE_TIME, NUMBERS,
                FIELD_NUMBER, FIELD_PHONE, FIELD_DATETIME, FOURTEEN_KEY, EIGHTEEN_KEY
            )
        }
        var painted = 0
        val screens = listOf("w800dp-h300dp-land", "w640dp-h360dp-land", "w800dp-h411dp-land", "w360dp-h640dp-port")
        for (screen in screens) {
            RuntimeEnvironment.setQualifiers("$screen-mdpi")
            for (design in designs) {
                choose(design)
                for (percent in listOf(0, 30, 45, 60)) {
                    ThemeManager.setKeyboardHeightPercent(context, percent)
                    for (gap in listOf(0, 4, 8, 12)) {
                        ThemeManager.setKeyVMarginDp(context, gap)
                        ThemeManager.setKeyHMarginDp(context, gap)
                        for (width in listOf(context.resources.displayMetrics.widthPixels, 200)) {
                            for (layout in layouts) {
                                val keys = KeyboardView(context).apply { setLayout(layout) }
                                keys.measure(
                                    View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
                                )
                                keys.layout(0, 0, keys.measuredWidth, keys.measuredHeight)
                                if (keys.drawn().bitmaps.isNotEmpty()) painted++
                            }
                        }
                    }
                }
            }
        }
        assertEquals(screens.size * designs.size * 4 * 4 * 2 * layouts.size, painted)
    }

    @Test
    fun theToolbarIconsOfTheReleasedThemesTakeTheirSecondaryInk() {
        val inks = listOf("shuishan", "light", "paper", "night", "ink").map { theme ->
            SkinChoice.of(context).choose(false, Look.Theme(theme))
            ThemeManager.keyboardPalette(context).icon
        }

        assertEquals(listOf(0x9FB5A3, 0x6A6F76, 0x6E6A5E, 0x86A6B0, 0x9A9A9A).map { it or (0xFF shl 24) }, inks)
    }

    @Test
    fun candidatesKeepTheDesignInkOnALightSkinWithAHeavilyShadedPhoto() {
        choose(
            SkinDesign(
                background = 0xD9E6F2,
                keyForeground = 0x14283C,
                photo = SkinPhoto(byteArrayOf(1)),
                photoShade = 0.6
            )
        )
        val strip = CandidateView(context)
        strip.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(46, View.MeasureSpec.EXACTLY)
        )
        strip.layout(0, 0, 411, 46)
        strip.setCandidates("ni", listOf("你", "泥").mapIndexed { at, text -> MsimeEngine.Candidate(text, "", "x", at) })

        val drawn = Recording().also { strip.draw(it) }

        val word = drawn.calls.single { it.startsWith("text 泥 ") }.split(" ")
        assertEquals(0xFF14283C.toInt(), word[4].toInt())
    }

    @Test
    fun aReleasedKeyStopsMovingAtOnceWhenTheSystemHasAnimationsOff() {
        choose(design)
        fun scales(durationScale: Float): Int {
            ReflectionHelpers.callStaticMethod<Unit>(
                ValueAnimator::class.java,
                "setDurationScale",
                ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, durationScale)
            )
            val keys = keyboard()
            val q = keys.cell("q")
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(0, 0, action, q.centerX(), q.centerY(), 0)
                keys.onTouchEvent(event)
                event.recycle()
                ShadowSystemClock.advanceBy(Duration.ofMillis(20))
            }
            return keys.drawn().drops.count { it != 0f }
        }

        try {
            assertEquals(0, scales(0f))
            assertTrue(scales(1f) > 0)
        } finally {
            scales(1f)
        }
    }

    @Test
    fun aSeeThroughThemeStillLeavesThePanelBehindTheKeysOpaque() {
        val root = LayoutInflater.from(ContextThemeWrapper(context, R.style.Theme_Msime))
            .inflate(R.layout.ime_input, null)
        SkinChoice.of(context).choose(false, Look.Theme("transparent_dark"))

        SkinSurfaces().apply(root, null)

        val column: View = root.findViewById(R.id.panel_root)
        assertEquals(ContextCompat.getColor(context, R.color.kb_bg), (column.background as ColorDrawable).color)
    }
}
