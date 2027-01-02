/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import app.msime.android.editor.Editors
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SwipeTable
import app.msime.android.settings.SettingKeys
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SwipeFactoryMarkTest {
    private fun ServiceHarness.keyboard(): KeyboardView = keyboardView

    private fun ServiceHarness.swipeDown(letter: Char) {
        val keyboard = keyboard()
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        fun field(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(keyboard) as List<*>
        val rows = field("rows").map { it as List<*> }
        val wanted = KeyAction.Letter(letter)
        val row = rows.indexOfFirst { line -> line.any { (it as KeyboardLayouts.Key).action == wanted } }
        val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == wanted }
        val cell = (field("keyRects")[row] as List<*>)[column] as RectF
        listOf(MotionEvent.ACTION_DOWN to 0f, MotionEvent.ACTION_MOVE to 40f, MotionEvent.ACTION_UP to 40f)
            .forEach { (action, moved) ->
                val event = MotionEvent.obtain(0, 0, action, cell.centerX(), cell.centerY() + moved, 0)
                keyboard.onTouchEvent(event)
                event.recycle()
            }
    }

    private fun swiped(letters: String, harness: ServiceHarness = ServiceHarness()): String {
        letters.forEach { harness.swipeDown(it) }
        return harness.committed.joinToString("")
    }

    private fun set(key: String, value: Boolean) {
        settingsPreferences().edit().putBoolean(key, value).commit()
    }

    @Test
    fun theFactoryMarksAreTypedInTheirChineseForms() = assertEquals("？！：；、（）", swiped("mnvbckl"))

    @Test
    fun hTypesAnAsteriskAndEnglishCASlash() {
        assertEquals("*", swiped("h"))
        val english = ServiceHarness()
        english.press(KeyAction.Language)
        assertEquals("/", swiped("c", english))
    }

    @Test
    fun aCustomDollarSignIsTypedAsItIs() {
        val harness = ServiceHarness()
        harness.keyboard().setSwipeSymbols(SwipeTable(mapOf("k" to "\$")), true, false)
        assertEquals("$", swiped("k", harness))
    }

    private fun swipedIntoField(paired: Boolean): String {
        set("opt_paired_punctuation", paired)
        val field = Editors.direct()
        swiped("k", ServiceHarness(editor = field))
        return field.marked
    }

    @Test
    fun aSwipedOpeningBracketBringsItsPartnerLikeThePressedKey() = assertEquals("（|）", swipedIntoField(paired = true))

    @Test
    fun aSwipedOpeningBracketStaysAloneWithPairingOff() = assertEquals("（|", swipedIntoField(paired = false))

    @Test
    fun theFactoryQuoteAlternates() = assertEquals("“”", swiped("xx"))

    @Test
    fun aWubiKeyboardTypesTheSameMarks() {
        settingsPreferences().edit().putInt("chinese_scheme", 2).commit()
        assertEquals("？", swiped("m"))
    }

    @Test
    fun withChinesePunctuationOffTheMarkStaysAscii() {
        set(SettingKeys.AndroidChinesePunctuation.STORAGE, false)
        assertEquals("?!", swiped("mn"))
    }

    @Test
    fun fullWidthWidensTheFactorySymbol() {
        set(SettingKeys.AndroidChinesePunctuation.STORAGE, false)
        set(SettingKeys.AndroidFullWidth.STORAGE, true)
        assertEquals("？＃", swiped("ms"))
    }

    @Test
    fun theEnglishKeyboardTypesTheFactorySymbolVerbatim() {
        set(SettingKeys.AndroidFullWidth.STORAGE, true)
        val harness = ServiceHarness()
        harness.press(KeyAction.Language)
        assertEquals("?:(", swiped("mvk", harness))
    }

    @Test
    fun aPasswordFieldTypesTheFactorySymbolVerbatim() {
        set(SettingKeys.AndroidFullWidth.STORAGE, true)
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertEquals("?:(", swiped("mvk", ServiceHarness(password)))
    }

    @Test
    fun theKeyFacesShowWhatWillBeTyped() {
        val harness = ServiceHarness()
        val keyboard = harness.keyboard()
        val corner = KeyboardView::class.java
            .getDeclaredMethod("cornerSymbol", KeyboardLayouts.Key::class.java)
            .also { it.isAccessible = true }
        val question = KeyboardLayouts.Key("m", "?", KeyAction.Letter('m'))
        assertEquals("？", corner.invoke(keyboard, question))
        harness.press(KeyAction.Language)
        assertEquals("?", corner.invoke(keyboard, question))
    }
}
