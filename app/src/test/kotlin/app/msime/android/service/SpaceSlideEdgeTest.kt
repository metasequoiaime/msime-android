/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.text.InputType
import android.view.KeyEvent
import app.msime.android.editor.EditorModel
import app.msime.android.editor.Editors
import app.msime.android.editor.TerminalModel
import app.msime.android.editor.TextEditorModel
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val LEFT = KeyboardLayouts.ACTION_SWIPE_LEFT
private const val RIGHT = KeyboardLayouts.ACTION_SWIPE_RIGHT
private const val UP = KeyboardLayouts.ACTION_SWIPE_UP
private const val DOWN = KeyboardLayouts.ACTION_SWIPE_DOWN

@RunWith(RobolectricTestRunner::class)
class SpaceSlideEdgeTest {
    private val readable = listOf<() -> TextEditorModel>(
        Editors::plain,
        { Editors.multiline() },
        Editors::web,
        { Editors.compose() },
        { Editors.flutter() },
        { Editors.reactNative() },
        Editors::sluggish
    )

    private fun EditorModel.arrows() = journal.count { it.startsWith("call sendKeyEvent") }

    private fun ServiceHarness.slide(direction: Int, steps: Int) = repeat(steps) { press(KeyAction.Space, direction) }

    private fun slid(editor: TextEditorModel, text: String, at: Int, direction: Int, steps: Int): Int {
        editor.replace(text)
        editor.tap(at)
        editor.settle()
        val keyboard = ServiceHarness(editor)
        keyboard.slide(direction, steps)
        editor.settle()
        assertEquals(text, editor.text)
        assertEquals(editor.framework.name, 0, editor.arrows())
        assertEquals(editor.selectionStart, editor.selectionEnd)
        return editor.selectionEnd.also { keyboard.stop() }
    }

    @Test
    fun aFastSlideStopsAtEitherEndWithoutAnArrowReachingTheApp() {
        for (editor in readable) {
            assertEquals(0, slid(editor(), "水杉输入", 2, LEFT, 9))
            assertEquals(4, slid(editor(), "水杉输入", 2, RIGHT, 9))
        }
    }

    @Test
    fun anEmptyFieldKeepsItsCursorAndSendsNothing() {
        for (editor in readable) {
            assertEquals(0, slid(editor(), "", 0, LEFT, 3))
            assertEquals(0, slid(editor(), "", 0, RIGHT, 3))
        }
    }

    @Test
    fun eachStepCrossesOneWholeCharacter() {
        val family = "👨‍👩‍👧"
        val text = "a${family}b"
        assertEquals(1, slid(Editors.plain(), text, 1 + family.length, LEFT, 1))
        assertEquals(1 + family.length, slid(Editors.plain(), text, 1, RIGHT, 1))
        assertEquals(1, slid(Editors.multiline(), "上\n下", 2, LEFT, 1))
    }

    @Test
    fun aSelectionClosesTowardsTheSlide() {
        for ((direction, end) in listOf(LEFT to 1, RIGHT to 3)) {
            val editor = Editors.plain()
            editor.replace("水杉输入")
            editor.select(1, 3)
            editor.settle()
            ServiceHarness(editor).slide(direction, 1)
            editor.settle()
            assertEquals(end to end, editor.selectionStart to editor.selectionEnd)
        }
    }

    @Test
    fun aPairLeftByASlideIsNoLongerSteppedOver() {
        val field = Editors.direct()
        val keyboard = ServiceHarness(editor = field)
        keyboard.press(KeyAction.Literal("（"))
        keyboard.reportCursor()
        keyboard.slide(LEFT, 1)
        keyboard.reportCursor()
        keyboard.slide(RIGHT, 1)
        keyboard.reportCursor()
        keyboard.press(KeyAction.Literal("）"))
        assertEquals("（）|）", field.marked)
    }

    @Test
    fun aTerminalAndAnUnreadableFieldStillGetArrows() {
        val byCharacter = TerminalModel(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD)
        for (editor in listOf<EditorModel>(Editors.terminal(), byCharacter, Editors.unreadable())) {
            ServiceHarness(editor).slide(LEFT, 2)
            editor.settle()
            assertEquals(4, editor.arrows())
            assertTrue(editor.journal.any { it.endsWith("${KeyEvent.KEYCODE_DPAD_LEFT}") })
        }
    }

    @Test
    fun theKeyboardIsToldWhenTheCursorStayed() {
        val editor = Editors.plain()
        editor.replace("水")
        editor.settle()
        val keyboard = ServiceHarness(editor)
        val told = List(3) {
            keyboard.slide(LEFT, 1)
            keyboard.input.cursorMoved
        }
        assertEquals(listOf(true, false, false), told)
    }

    private fun lineMoves(editor: TextEditorModel, text: String, at: Int, direction: Int): List<String> {
        editor.replace(text)
        editor.tap(at)
        editor.settle()
        val keyboard = ServiceHarness(editor)
        keyboard.slide(direction, 1)
        editor.settle()
        assertEquals(editor.arrows() > 0, keyboard.input.cursorMoved)
        return editor.journal.filter { it.startsWith("call sendKeyEvent") }
    }

    @Test
    fun slidingUpAndDownChangesLinesWhereThereIsTextThatWay() {
        for ((direction, key) in listOf(UP to KeyEvent.KEYCODE_DPAD_UP, DOWN to KeyEvent.KEYCODE_DPAD_DOWN)) {
            val sent = lineMoves(Editors.multiline(), "上面\n中间\n下面", 4, direction)
            assertEquals(true, sent.isNotEmpty() && sent.all { it.endsWith("$key") })
        }
        assertEquals(emptyList<String>(), lineMoves(Editors.multiline(), "上面\n下面", 0, UP))
        assertEquals(emptyList<String>(), lineMoves(Editors.multiline(), "上面\n下面", 5, DOWN))
    }

    @Test
    fun aSingleLineFieldNeverGetsAnUpOrDownArrowThatCouldLeaveIt() {
        for (direction in listOf(UP, DOWN)) {
            assertEquals(emptyList<String>(), lineMoves(Editors.plain(), "水杉输入", 2, direction))
        }
    }

    @Test
    fun slidingUpAndDownWhileComposingSendsNothing() {
        val editor = Editors.multiline()
        val keyboard = ServiceHarness(editor)
        keyboard.type("ni")
        keyboard.slide(UP, 2)
        keyboard.slide(DOWN, 2)
        assertEquals(0, editor.arrows())
        assertEquals("ni", keyboard.engine.raw())
    }
}
