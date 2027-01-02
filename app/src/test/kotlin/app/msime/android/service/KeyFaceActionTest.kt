/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.settings.ChineseScheme
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class KeyFaceActionTest {
    private fun harness(layout: Int? = null, scheme: ChineseScheme? = null): ServiceHarness {
        val editor = settingsPreferences().edit()
        if (layout != null) editor.putInt(SettingKeys.AndroidKeyboardType.STORAGE, layout)
        if (scheme != null) editor.putInt(SettingKeys.InputSchema.STORAGE, scheme.stored)
        editor.commit()
        return ServiceHarness(InputType.TYPE_CLASS_TEXT)
    }

    private fun ServiceHarness.laidOut(): KeyboardView = keyboardView.also {
        it.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        it.layout(0, 0, it.measuredWidth, it.measuredHeight)
    }

    private fun ServiceHarness.faces(): List<String> {
        val texts = mutableListOf<String>()
        laidOut().draw(
            object : Canvas() {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                    texts.add(text)
                }
            }
        )
        return texts
    }

    private fun ServiceHarness.shiftColour(): Int {
        val colours = mutableListOf<Int>()
        laidOut().draw(
            object : Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
                override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                    if (rect.left < 20f && rect.top > 100f && rect.top < 150f) colours.add(paint.color)
                }
            }
        )
        return colours.last()
    }

    private fun ServiceHarness.tap(action: KeyAction, heldFor: Long = 0) {
        val view = laidOut()
        fun read(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(view) as List<*>
        val rows = read("rows").map { it as List<*> }
        val row = rows.indexOfFirst { line -> line.any { (it as KeyboardLayouts.Key).action == action } }
        val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == action }
        val cell = (read("keyRects")[row] as List<*>)[column] as RectF
        for (touch in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 0, touch, cell.centerX(), cell.centerY(), 0)
            view.onTouchEvent(event)
            event.recycle()
            if (touch == MotionEvent.ACTION_DOWN && heldFor > 0) {
                shadowOf(Looper.getMainLooper()).idleFor(heldFor, TimeUnit.MILLISECONDS)
            }
        }
    }

    @Test
    fun aWordBeingSpelledInEnglishOnNineKeysIsDroppedOnlyByAKeyThatSaysSo() {
        val harness = harness(SettingsStore.KEYBOARD_9)
        assertTrue("表情" in harness.faces())
        harness.press(KeyAction.Language)
        "43556".forEach { harness.press(KeyAction.Digit(it)) }
        assertTrue(harness.engine.composing())

        val faces = harness.faces()
        assertTrue(faces.toString(), "重输" in faces)
        assertFalse(faces.toString(), "表情" in faces || "换行" in faces)

        harness.tap(KeyAction.Retype)
        assertFalse(harness.engine.composing())
        assertTrue("表情" in harness.faces())
    }

    @Test
    fun theSeparatorFaceOfTheShiftKeySeparatesSyllables() {
        val harness = harness()
        harness.type("xi")

        assertTrue("分词" in harness.faces())
        harness.tap(KeyAction.Shift)
        harness.type("an")

        assertEquals("xi'an", harness.engine.raw())
    }

    @Test
    fun holdingTheSeparatorFaceSwitchesToCapitals() {
        val harness = harness()
        harness.type("i")

        harness.tap(KeyAction.Shift, heldFor = 1000)

        assertEquals("i", harness.engine.raw())
        assertTrue("P" in harness.faces())
    }

    @Test
    fun theSeparatorFaceGivesWayToShiftWhileCapitalsAreOn() {
        val harness = harness()
        harness.type("i")
        val plain = harness.shiftColour()

        harness.tap(KeyAction.Shift, heldFor = 1000)
        assertFalse("分词" in harness.faces())
        assertNotEquals(plain, harness.shiftColour())

        harness.type("p")
        assertTrue("分词" in harness.faces())
        assertEquals(plain, harness.shiftColour())
    }

    @Test
    fun schemesThatTakeNoSeparatorKeepTheShiftKey() {
        val harness = harness(scheme = ChineseScheme.SHUANGPIN)
        harness.type("ni")

        assertTrue(harness.engine.composing())
        assertFalse("分词" in harness.faces())
    }

    @Test
    fun theShiftKeyPrintsTheCutItsSwipeMakes() {
        for (scheme in listOf(ChineseScheme.QUANPIN, ChineseScheme.SHUANGPIN)) {
            val harness = harness(scheme = scheme)
            assertEquals(1, harness.faces().count { it == "'" })
            harness.type("ni")
            assertEquals(1, harness.faces().count { it == "'" })
        }
    }

    @Test
    fun theShiftKeyPrintsNoCutWhileSymbolSwipesAreOff() {
        settingsPreferences().edit().putInt("swipe_symbol_direction", 0).commit()
        assertFalse("'" in harness().faces())
    }

    @Test
    fun theSeparatorKeyOfTheGroupedKeyboardShowsTheQuoteItTypesWhenIdle() {
        val harness = harness(SettingsStore.KEYBOARD_14)

        val faces = harness.faces()
        assertFalse(faces.toString(), "分词" in faces)
        assertTrue(faces.toString(), "‘" in faces)
    }

    @Test
    fun theEnterKeyDropsItsActionFaceWhileItOnlyConfirmsThePinyin() {
        val harness = harness()
        harness.enterField(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_SEND)
        val idle = harness.spokenEnter()

        harness.type("ni")
        assertEquals("确定", harness.spokenEnter())
        assertEquals("发送", idle)

        harness.press(KeyAction.Delete)
        harness.press(KeyAction.Delete)
        harness.press(KeyAction.Language)
        harness.type("hi")
        assertEquals("发送", harness.spokenEnter())
    }

    private fun ServiceHarness.spokenEnter(): String {
        val view = laidOut()
        val method = KeyboardView::class.java.getDeclaredMethod("spokenEnter").also { it.isAccessible = true }
        return view.context.getString(method.invoke(view) as Int)
    }
}
