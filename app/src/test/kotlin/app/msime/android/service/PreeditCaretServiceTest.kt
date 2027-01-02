/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import app.msime.android.R
import app.msime.android.editor.Editors
import app.msime.android.editor.TextEditorModel
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.PreeditChip
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class PreeditCaretServiceTest {
    private val ServiceHarness.readingChip: PreeditChip get() = rootView.findViewById(R.id.preedit_chip)

    private fun PreeditChip.drawnCaret(): Any? =
        PreeditChip::class.java.getDeclaredField("caret").also { it.isAccessible = true }.get(this)

    private fun ServiceHarness.slide(right: Boolean, times: Int = 1) = repeat(times) {
        press(
            KeyAction.Space,
            if (right) KeyboardLayouts.ACTION_SWIPE_RIGHT else KeyboardLayouts.ACTION_SWIPE_LEFT
        )
    }

    @Test
    fun aWrongKeyInTheMiddleIsFixedWithoutRetypingTheRest() {
        val keyboard = ServiceHarness()
        keyboard.type("nuhao")
        assertEquals(6, keyboard.readingChip.drawnCaret())

        keyboard.slide(right = false, times = 3)
        assertEquals(2, keyboard.readingChip.drawnCaret())
        keyboard.press(KeyAction.Delete)
        keyboard.type("i")

        assertEquals("ni'hao", keyboard.readingChip.getText())
        assertEquals(2, keyboard.readingChip.drawnCaret())
        keyboard.press(KeyAction.Space)
        assertEquals("你好", keyboard.screen)
    }

    @Test
    fun tappingTheSpellingPutsTheCaretThere() {
        val keyboard = ServiceHarness()
        keyboard.type("nihao")

        keyboard.readingChip.onTap?.invoke(4)

        assertEquals(4, keyboard.readingChip.drawnCaret())
        assertEquals("nihao", keyboard.engine.raw())
    }

    @Test
    fun withTheSettingOffTheCaretShowsOnlyAfterItLeavesTheEnd() {
        settingsPreferences().edit().putBoolean("android.preedit_caret", false).commit()
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        assertNull(keyboard.readingChip.drawnCaret())

        keyboard.slide(right = false)
        assertEquals(5, keyboard.readingChip.drawnCaret())
        keyboard.slide(right = true)

        assertNull(keyboard.readingChip.drawnCaret())
    }

    @Test
    fun theCaretStopsAtTheStartAndNothingIsTypedOrSent() {
        val keyboard = ServiceHarness()
        keyboard.type("ni")

        keyboard.slide(right = false, times = 5)

        assertEquals(0, keyboard.readingChip.drawnCaret())
        assertEquals("ni", keyboard.engine.raw())
        assertEquals(emptyList<String>(), keyboard.edits.filter { it.startsWith("key ") })
        assertEquals(emptyList<String>(), keyboard.committed)
    }

    @Test
    fun nineKeyReadingsMoveTheirCaretToo() {
        settingsPreferences().edit().putInt("keyboard_type", SettingsStore.KEYBOARD_9).commit()
        val keyboard = ServiceHarness()
        "64426".forEach { keyboard.press(KeyAction.Digit(it)) }

        keyboard.slide(right = false)

        assertEquals(5, keyboard.readingChip.drawnCaret())
        assertEquals("64426", keyboard.engine.raw())
    }

    private val frameworks = listOf<() -> TextEditorModel>(
        Editors::plain,
        { Editors.multiline() },
        Editors::web,
        { Editors.compose() },
        { Editors.flutter() },
        { Editors.reactNative() },
        Editors::sluggish
    )

    @Test
    fun theCursorInTheAppFollowsTheCaretAndTheWordLandsWhole() {
        for (editor in frameworks.map { it() }) {
            val name = editor.framework.name
            editor.replace("前后")
            editor.tap(1)
            editor.settle()
            val keyboard = ServiceHarness(editor)
            keyboard.type("nuhao")
            repeat(3) {
                keyboard.slide(right = false)
                editor.settle()
            }
            assertEquals(name, "前nu|'hao后", editor.also { it.settle() }.marked)
            assertEquals(name, "nu'hao", editor.composing)

            keyboard.press(KeyAction.Delete)
            keyboard.type("i")
            assertEquals(name, "前ni|'hao后", editor.also { it.settle() }.marked)
            keyboard.press(KeyAction.Space)

            assertEquals(name, "前你好|后", editor.also { it.settle() }.marked)
            keyboard.stop()
        }
    }

    @Test
    fun theCursorInTheAppComesBackToTheEndWithTheCaret() {
        val editor = Editors.plain()
        val keyboard = ServiceHarness(editor)
        keyboard.type("ni")
        keyboard.slide(right = false)
        editor.settle()
        assertEquals("n|i", editor.marked)
        keyboard.slide(right = true)
        editor.settle()
        assertEquals("ni|", editor.marked)
        assertEquals("ni", keyboard.engine.raw())
    }

    @Test
    fun aTapInTheAppInsideTheSpellingStillLeavesIt() {
        val editor = Editors.plain()
        val keyboard = ServiceHarness(editor)
        keyboard.type("nihao")
        keyboard.slide(right = false)
        editor.settle()

        editor.tap(1)
        editor.settle()

        assertEquals("n|ihao", editor.marked)
        assertEquals("", keyboard.engine.raw())
    }

    @Test
    fun aFieldTooShortForTheSpellingKeepsItsText() {
        val editor = Editors.limited(5)
        editor.replace("12")
        editor.settle()
        val keyboard = ServiceHarness(editor)
        keyboard.type("nihao")
        editor.settle()
        val before = editor.marked.replace("|", "")
        keyboard.slide(right = false, times = 2)
        editor.settle()
        assertEquals(before, editor.marked.replace("|", ""))
    }

    @Test
    fun aTapAtTheEndOfTheSpellingBringsTheCaretBackToo() {
        val editor = Editors.plain()
        val keyboard = ServiceHarness(editor)
        keyboard.type("niha")
        keyboard.slide(right = false, times = 2)
        editor.settle()

        editor.tap(editor.composingEnd)
        editor.settle()
        keyboard.type("o")
        editor.settle()

        assertEquals("nihao", keyboard.engine.raw())
        assertEquals("ni'hao|", editor.marked)
    }

    @Test
    fun anAppThatEmptiesItsFieldBeforeTheCaretAtTheFrontGetsNothingBack() {
        for (editor in frameworks.map { it() }) {
            val keyboard = ServiceHarness(editor)
            keyboard.type("ni")
            keyboard.slide(right = false, times = 2)
            editor.settle()

            editor.clearByApp()
            keyboard.service.onFinishInputView(true)
            editor.settle()

            assertEquals(editor.framework.name, "", editor.text)
            keyboard.stop()
        }
    }

    @Test
    fun anAppThatEmptiesItsFieldMidwayGetsNothingBack() {
        for (editor in frameworks.map { it() }) {
            val keyboard = ServiceHarness(editor)
            keyboard.type("nihao")
            keyboard.slide(right = false, times = 2)
            editor.settle()

            editor.clearByApp()
            editor.settle()

            assertEquals(editor.framework.name, "", editor.text)
            keyboard.stop()
        }
    }

    @Test
    fun leavingTheFieldPutsTheCursorAfterTheSpelling() {
        val editor = Editors.plain()
        val keyboard = ServiceHarness(editor)
        keyboard.type("nihao")
        keyboard.slide(right = false, times = 2)
        editor.settle()

        keyboard.service.onFinishInputView(true)
        editor.settle()

        assertEquals("nihao|", editor.marked)
    }

    @Test
    fun leavingAfterTheAppLetGoOfTheSpellingDoesNotRepeatIt() {
        val editor = Editors.plain()
        editor.replace("前文")
        editor.settle()
        val keyboard = ServiceHarness(editor)
        keyboard.type("nihao")
        keyboard.slide(right = false, times = 2)
        editor.settle()
        editor.connection.finishComposingText()

        keyboard.service.onFinishInputView(false)
        editor.settle()

        assertEquals("前文nihao", editor.text)
    }

    @Test
    fun leavingAFieldThatStopsAnsweringKeepsTheTextBeforeTheSpelling() {
        val editor = Editors.plain()
        editor.replace("前文内容")
        editor.settle()
        val keyboard = ServiceHarness(editor)
        keyboard.type("nihao")
        keyboard.slide(right = false, times = 3)
        editor.settle()
        editor.readable = false

        keyboard.service.onFinishInputView(false)
        editor.settle()

        assertEquals("前文内容ni'hao", editor.text)
    }

    @Test
    fun japaneseKanaMoveTheCursorInTheAppToo() {
        val editor = Editors.plain()
        val keyboard = ServiceHarness(editor)
        keyboard.pickLanguage("日文")
        keyboard.type("kana")
        keyboard.slide(right = false)
        editor.settle()
        assertEquals("か|な", editor.marked)
    }

    @Test
    fun withTheSettingOffNineKeyHidesItsCaretAtTheEndAndATapStillPlacesIt() {
        settingsPreferences().edit().putBoolean("android.preedit_caret", false)
            .putInt("keyboard_type", SettingsStore.KEYBOARD_9).commit()
        val keyboard = ServiceHarness()
        "64426".forEach { keyboard.press(KeyAction.Digit(it)) }
        assertNull(keyboard.readingChip.drawnCaret())

        keyboard.readingChip.onTap?.invoke(0)
        assertEquals(0, keyboard.readingChip.drawnCaret())
    }

    @Test
    fun aHiddenSpellingAppearsWhileItsCaretIsAwayFromTheEnd() {
        settingsPreferences().edit().putString("appearance.candidate_window_preedit_style", "empty").commit()
        val keyboard = ServiceHarness()
        keyboard.type("nihao")
        assertEquals(false, keyboard.readingChip.isShown)

        keyboard.slide(right = false)
        assertEquals("ni'hao", keyboard.readingChip.getText())
        assertEquals(5, keyboard.readingChip.drawnCaret())
    }
}
