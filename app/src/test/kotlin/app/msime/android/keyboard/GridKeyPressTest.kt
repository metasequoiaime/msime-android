/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.panels.PopupLayer
import app.msime.android.skin.Look
import app.msime.android.skin.SkinChoice
import app.msime.android.skin.SkinDesign
import app.msime.android.skin.SkinLibrary
import app.msime.android.skin.paint.KeyFace
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
class GridKeyPressTest {
    private val context = RuntimeEnvironment.getApplication().also { it.setTheme(R.style.Theme_Msime) }

    private class Faces(private val cell: RectF) : Canvas() {
        val fills = mutableListOf<Any>()

        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            if (abs(rect.centerX() - cell.centerX()) < 1f && abs(rect.top - cell.top) < 1f) {
                fills.add(paint.color)
            }
        }

        override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) {
            val x = left + bitmap.width / 2f
            val y = top + bitmap.height / 2f
            if (abs(x - cell.centerX()) < 3f && abs(y - cell.centerY()) < 3f) fills.add(bitmap)
        }
    }

    private class Pressed(val bubble: Boolean, val rest: List<Any>, val held: List<Any>, val skin: SkinDesign?)

    private fun press(layout: KeyboardLayout, wanted: (KeyAction) -> Boolean): Pressed {
        val root = LayoutInflater.from(context).inflate(R.layout.ime_input, null) as FrameLayout
        val overlay = root.findViewById<PopupLayer>(R.id.popup_overlay)
        val keyboard = root.findViewById<KeyboardView>(R.id.keyboard_view)
        keyboard.setLayout(layout)
        keyboard.setKeyPopup(KeyPopup(overlay))
        keyboard.setListener(object : KeyboardView.Listener {
            override fun onKey(key: KeyboardLayouts.Key, action: Int) = Unit

            override fun onHeightChanged() = Unit
        })
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.AT_MOST)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        val cell = cell(keyboard, wanted)
        val rest = faces(keyboard, cell)
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, cell.centerX(), cell.centerY(), 0)
        keyboard.dispatchTouchEvent(down)
        down.recycle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        val bubble = (0 until overlay.childCount).map(overlay::getChildAt)
            .any { it.javaClass.simpleName == "PreviewView" && it.visibility == View.VISIBLE }
        return Pressed(bubble, rest, faces(keyboard, cell), keyboard.skinDesign)
    }

    private fun cell(keyboard: KeyboardView, wanted: (KeyAction) -> Boolean): RectF {
        fun field(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(keyboard) as List<*>

        val rows = field("rows").map { it as List<*> }
        val row = rows.indexOfFirst { line -> line.any { wanted((it as KeyboardLayouts.Key).action) } }
        val column = rows[row].indexOfFirst { wanted((it as KeyboardLayouts.Key).action) }
        return (field("keyRects")[row] as List<*>)[column] as RectF
    }

    private fun faces(view: View, cell: RectF): List<Any> = Faces(cell).also(view::draw).fills

    private fun assertOnlyShades(pressed: Pressed) {
        assertEquals(false, pressed.bubble)
        assertTrue("nothing painted under the key", pressed.rest.isNotEmpty())
        assertNotEquals(pressed.rest, pressed.held)
    }

    private fun assertOnlyShadesWearing(design: SkinDesign) {
        wear(design)
        val pressed = nine()
        assertEquals(design, pressed.skin)
        assertOnlyShades(pressed)
    }

    private fun wear(design: SkinDesign) {
        val id = checkNotNull(SkinLibrary.of(context).save("测试", design))
        SkinChoice.of(context).choose(false, Look.Design(id, design))
        SkinChoice.of(context).choose(true, Look.Design(id, design))
    }

    private fun nine() = press(KeyboardLayout.NINE_KEY) { it == KeyAction.Digit('5') }

    private fun grid(layout: KeyboardLayout) = press(layout) { it == KeyAction.Direct('5') }

    private fun luminance(color: Int) = ColorUtils.calculateLuminance(color or 0xFF000000.toInt())

    @Test
    fun aNineKeyOnlyShades() = assertOnlyShades(nine())

    @Test
    fun theNumberGridOnlyShades() = assertOnlyShades(grid(KeyboardLayout.NUMBER_GRID))

    @Test
    fun theFieldKeypadsOnlyShade() {
        assertOnlyShades(grid(KeyboardLayout.FIELD_NUMBER))
        assertOnlyShades(grid(KeyboardLayout.FIELD_PHONE))
        assertOnlyShades(grid(KeyboardLayout.FIELD_DATETIME))
    }

    @Test
    @Config(qualifiers = "+night")
    fun aNineKeyShowsThePressInTheDarkTheme() = assertOnlyShades(nine())

    @Test
    fun aNineKeyShowsThePressUnderALightSkin() {
        assertOnlyShadesWearing(SkinDesign(keyBackground = 0xFFFFFF, keyForeground = 0x000000))
    }

    @Test
    fun aNineKeyShowsThePressUnderADarkSkin() {
        assertOnlyShadesWearing(SkinDesign(keyBackground = 0x202020, keyForeground = 0xFFFFFF))
    }

    @Test
    fun aHeldSkinFaceDarkensWhenLightAndBrightensWhenDark() {
        assertTrue(luminance(KeyFace(0xFFFFFF, 1f).held().color) < luminance(0xFFFFFF))
        assertTrue(luminance(KeyFace(0x202020, 1f).held().color) > luminance(0x202020))
        assertTrue(KeyFace(0xFFFFFF, 0f).held().opacity > 0f)
    }

    @Test
    fun theLetterKeyboardKeepsItsBubble() =
        assertTrue(press(KeyboardLayout.QWERTY) { it == KeyAction.Letter('g') }.bubble)
}
