/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.graphics.Typeface
import android.os.Looper
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import app.msime.android.editor.EditorModel
import app.msime.android.editor.Editors
import app.msime.android.editor.TextEditorModel
import app.msime.android.ime.EditorGateway
import app.msime.android.ime.TextEraser
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayout
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SpokenNode
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

private const val HELD = 1000L
private const val OPENS = 13f
private const val STEP = 13f

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class DeleteSlideEraseTest {
    private class Finger(val harness: ServiceHarness) {
        val view: KeyboardView = harness.keyboardView.also {
            it.measure(
                View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
        }
        val key = cell()

        private fun read(name: String) = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(view)

        private fun cell(): RectF {
            val rows = (read("rows") as List<*>).map { it as List<*> }
            val row = rows.indexOfFirst { line ->
                line.any { (it as KeyboardLayouts.Key).action == KeyAction.Delete }
            }
            val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == KeyAction.Delete }
            return ((read("keyRects") as List<*>)[row] as List<*>)[column] as RectF
        }

        @Suppress("UNCHECKED_CAST")
        fun clearAction(): () -> Unit {
            val method = KeyboardView::class.java.getDeclaredMethod("spokenKeys").also { it.isAccessible = true }
            val nodes = method.invoke(view) as List<SpokenNode>
            return nodes.flatMap { it.actions }.single { it.first == "清空" }.second
        }

        private fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(0, 0, action, x, y, 0)
            view.onTouchEvent(event)
            event.recycle()
        }

        fun down() = send(MotionEvent.ACTION_DOWN, key.centerX(), key.centerY())

        fun hold(millis: Long = HELD) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)

        fun slide(by: Float) = send(MotionEvent.ACTION_MOVE, key.centerX() - by, key.centerY())

        fun toTheEdge() = send(MotionEvent.ACTION_MOVE, 4f, key.centerY())

        fun up(by: Float = 0f) = send(MotionEvent.ACTION_UP, key.centerX() - by, key.centerY())

        fun cancel() = send(MotionEvent.ACTION_CANCEL, key.centerX(), key.centerY())

        fun erase(notches: Int) {
            slide(OPENS)
            slide(notches * STEP)
        }

        fun secondFinger() {
            val pointers = Array(2) { index -> MotionEvent.PointerProperties().also { it.id = index } }
            val places = Array(2) {
                MotionEvent.PointerCoords().also { place ->
                    place.x = 20f
                    place.y = 20f
                }
            }
            val event = MotionEvent.obtain(
                0, 0, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
                2, pointers, places, 0, 0, 1f, 1f, 0, 0, 0, 0
            )
            view.onTouchEvent(event)
            event.recycle()
        }
    }

    private fun finger(field: EditorModel) = Finger(ServiceHarness(editor = field))

    @Test
    fun slidingLeftDeletesOneCharacterPerNotchAtOnce() {
        val field = Editors.direct("明天下午三点见")
        val finger = finger(field)
        finger.down()
        finger.erase(3)

        assertEquals("明天下午", field.text)
        assertEquals(field.selectionStart, field.selectionEnd)
        finger.hold()
        finger.up(39f)

        assertEquals("明天下午", field.text)
    }

    @Test
    fun wordsDigitsAndSpacesGoAndComeBackOneCharacterAtATime() {
        val text = "见 Friday-7 12"
        val field = Editors.direct(text)
        val finger = finger(field)
        finger.down()
        for (gone in 1..text.length) {
            finger.erase(gone)
            assertEquals(text.dropLast(gone), field.text)
        }
        for (gone in text.length - 1 downTo 4) {
            finger.erase(gone)
            assertEquals(text.dropLast(gone), field.text)
        }
        finger.up(52f)

        assertEquals("见 Friday-", field.text)
    }

    @Test
    fun slidingBackRestoresAndLettingGoAtTheStartDeletesNothing() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.erase(4)
        finger.erase(2)
        assertEquals("一二三四", field.text)
        finger.slide(0f)
        finger.up()

        assertEquals("一二三四五六", field.text)
        assertEquals(6, field.selectionStart)
        assertEquals(6, field.selectionEnd)
    }

    @Test
    fun aWholeEmojiCountsAsOneNotch() {
        val field = Editors.direct("好👨‍👩‍👧👍🏽")
        val finger = finger(field)
        finger.down()
        finger.erase(2)
        finger.hold()
        finger.up(26f)

        assertEquals("好", field.text)
    }

    @Test
    fun holdingDeletesNothingAndTheSliderFollowsFromThere() {
        val field = Editors.direct("一二三四五六七八")
        val finger = finger(field)
        finger.down()
        finger.hold(5_000)
        assertEquals("一二三四五六七八", field.text)
        finger.erase(3)
        finger.up(39f)
        assertEquals("一二三四五", field.text)

        finger.down()
        finger.hold()
        finger.up()
        assertEquals("一二三四五", field.text)
    }

    @Test
    fun aShortPressStillDeletesOneCharacter() {
        val field = Editors.direct("一二三")
        val finger = finger(field)
        finger.down()
        finger.up()

        assertEquals("一二", field.text)
    }

    @Test
    fun restingAtTheFarEndKeepsDeletingAndTheWayBackRestoresAll() {
        val field = Editors.direct("一".repeat(400))
        val finger = finger(field)
        finger.down()
        finger.toTheEdge()
        val reached = field.text.length
        finger.hold(3_000)
        assertTrue(field.text.length < reached - 40)

        finger.slide(0f)
        finger.hold(3_000)
        assertEquals(400, field.text.length)
        finger.up()

        assertEquals(400, field.text.length)
    }

    @Test
    fun theTextAfterTheCursorStays() {
        val field = Editors.direct("一二三四五六", at = 3)
        val finger = finger(field)
        finger.down()
        finger.toTheEdge()
        finger.up(300f)

        assertEquals("四五六", field.text)
    }

    @Test
    fun aSelectionIsNotSlidAndHoldingDeletesItAndGoesOn() {
        val field = Editors.direct("一二三四五六")
        field.select(3, 5)
        val finger = finger(field)
        finger.down()
        finger.erase(3)
        assertEquals("一二三四五六", field.text)
        finger.cancel()

        finger.down()
        finger.hold(HELD)
        finger.up()
        assertEquals("六", field.text)
    }

    @Test
    fun textThatChangedMeanwhileIsNeitherDeletedNorRestoredInto() {
        for (change in listOf<(TextEditorModel) -> Unit>({ it.select(0, 3) }, { it.tap(1) })) {
            val field = Editors.direct("一二三四五六")
            val finger = finger(field)
            finger.down()
            finger.erase(2)
            change(field)
            finger.slide(5 * STEP)
            finger.slide(0f)
            finger.up()

            assertEquals("一二三四", field.text)
        }
    }

    @Test
    fun whatComesBackKeepsTheStyleTheAppGaveIt() {
        val field = Editors.direct("好@某人")
        val put = ArrayList<CharSequence>()
        val styled = SpannableString("好@某人").apply { setSpan(StyleSpan(Typeface.BOLD), 1, 4, 0) }
        val connection = object : InputConnectionWrapper(field.connection, false) {
            override fun getTextBeforeCursor(count: Int, flags: Int): CharSequence? =
                if (flags == InputConnection.GET_TEXT_WITH_STYLES) styled else super.getTextBeforeCursor(count, flags)

            override fun commitText(text: CharSequence?, position: Int): Boolean {
                text?.let(put::add)
                return super.commitText(text, position)
            }
        }
        val eraser = TextEraser.over(EditorGateway({ connection }, { null }) {})!!
        eraser.eraseTo(3)
        eraser.eraseTo(0)

        assertEquals("好@某人", field.text)
        assertEquals(1, (put.single() as Spanned).getSpans(0, 3, StyleSpan::class.java).size)
    }

    @Test
    fun anEmbeddedPictureIsNeverDeleted() {
        val field = Editors.direct("前\uFFFC后来的字")
        val finger = finger(field)
        finger.down()
        finger.toTheEdge()
        finger.hold(3_000)
        assertEquals("前\uFFFC", field.text)
        finger.slide(0f)
        finger.up()

        assertEquals("前\uFFFC后来的字", field.text)
    }

    @Test
    fun aTapThatDriftsLeftDeletesOneCharacterAndSoDoesASlideOfOneNotch() {
        val field = Editors.direct("keyboard")
        val finger = finger(field)
        finger.down()
        finger.slide(20f)
        finger.up(20f)
        assertEquals("keyboar", field.text)

        finger.down()
        finger.slide(20f)
        finger.hold()
        finger.up(20f)
        assertEquals("keyboa", field.text)
    }

    @Test
    fun aTapThatDriftsLeftInsideAFreshPairStillTakesBoth() {
        val field = Editors.direct("")
        val finger = finger(field)
        finger.harness.press(KeyAction.Punctuation('('))
        finger.harness.reportCursor()
        assertEquals("（）", field.text)

        finger.down()
        finger.slide(20f)
        finger.harness.reportCursor()
        finger.up(20f)

        assertEquals("", field.text)
    }

    @Test
    fun aSlideThatWasRefusedStaysPutEvenWhenTheTextLooksTheSameAgain() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.erase(2)
        field.tap(1)
        finger.slide(3 * STEP)
        field.tap(4)
        finger.slide(4 * STEP)
        finger.toTheEdge()
        finger.hold(3_000)
        finger.cancel()

        assertEquals("一二三四", field.text)
    }

    @Test
    fun aCandidateChosenDuringTheSlideIsNotFollowedByItsOldLetters() {
        for (leave in listOf<(Finger) -> Unit>({ it.slide(3 * STEP) }, Finger::cancel)) {
            val field = Editors.direct("正文")
            val finger = finger(field)
            finger.harness.type("nihao")
            finger.down()
            finger.erase(1)
            finger.hold()
            finger.harness.keys.onCandidateSelected(0)
            val chosen = field.text
            leave(finger)
            finger.up()

            assertFalse(finger.harness.engine.composing())
            assertEquals(chosen, field.text)
        }
    }

    @Test
    fun aTextAsLongAsTheWindowIsErasedOnWholeCharactersAndComesBack() {
        for (text in listOf("一".repeat(5_000), "字" + "😀".repeat(3_000), "e\u0301".repeat(3_000))) {
            val field = Editors.direct(text)
            val finger = finger(field)
            finger.down()
            finger.toTheEdge()
            finger.hold(60_000)
            val left = field.text
            assertTrue(left.isNotEmpty())
            assertTrue(text.startsWith(left))
            assertFalse(left.last().isHighSurrogate() || left.last() == 'e')
            finger.slide(0f)
            finger.up()

            assertEquals(text, field.text)
        }
    }

    @Test
    fun aQuickDriftEndedByTheNextFingerDeletesOneCharacter() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.slide(25f)
        finger.secondFinger()

        assertEquals("一二三四五", field.text)
    }

    @Test
    fun aKeyboardHiddenDuringTheSlidePutsTheTextBack() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.erase(4)
        finger.view.visibility = View.GONE
        ReflectionHelpers.callInstanceMethod<Unit>(
            View::class.java,
            finger.view,
            "dispatchVisibilityChanged",
            ReflectionHelpers.ClassParameter.from(View::class.java, finger.view),
            ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, View.GONE)
        )

        assertEquals("一二三四五六", field.text)
    }

    @Test
    fun theBackGestureStaysOffTheDeleteKey() {
        val finger = finger(Editors.direct("一二三"))
        val kept = finger.view.systemGestureExclusionRects.single()

        assertTrue(kept.contains(finger.key.centerX().toInt(), finger.key.centerY().toInt()))
        assertTrue(kept.right >= finger.key.right.toInt())
    }

    @Test
    fun aCancelledTouchAndASecondFingerPutTheCursorBack() {
        for (leave in listOf(Finger::cancel, Finger::secondFinger)) {
            val field = Editors.direct("一二三四五六")
            val finger = finger(field)
            finger.down()
            finger.erase(4)
            leave(finger)

            assertEquals("一二三四五六", field.text)
            assertEquals(6, field.selectionStart)
        }
    }

    @Test
    fun whileSpellingOnlyTheLettersGoAndComeBack() {
        val field = Editors.direct("正文")
        val finger = finger(field)
        finger.harness.type("nihao")
        val chip = finger.harness.rootView
            .findViewById<app.msime.android.keyboard.PreeditChip>(app.msime.android.R.id.preedit_chip)
        finger.down()
        finger.erase(2)
        assertEquals("nih", finger.harness.engine.raw())
        assertEquals("ni'h", chip.getText())
        finger.erase(1)
        assertEquals("niha", finger.harness.engine.raw())
        finger.toTheEdge()
        assertFalse(finger.harness.engine.composing())
        finger.slide(0f)
        finger.up()

        assertEquals("nihao", finger.harness.engine.raw())
        assertEquals("ni'hao", chip.getText())
        finger.down()
        finger.slide(OPENS)
        finger.toTheEdge()
        finger.up(300f)
        assertFalse(finger.harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun aFieldThatTakesKeysOnlyIsLeftAlone() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.harness.enterField(InputType.TYPE_NULL)
        finger.down()
        finger.erase(3)

        assertEquals(6, field.selectionStart)
        finger.up(60f)
    }

    @Test
    fun aKeyboardThatChangesUnderTheFingerDeletesNothing() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.down()
        finger.erase(4)
        finger.view.setLayout(KeyboardLayout.NUMBER_PAGE)
        finger.up(60f)

        assertEquals("一二三四五六", field.text)
        assertEquals(6, field.selectionStart)
    }

    @Test
    fun anEmptyFieldHasNothingToSlide() {
        val field = Editors.direct("")
        val finger = finger(field)
        finger.down()
        finger.erase(3)
        finger.up(60f)

        assertEquals("", field.text)
    }

    @Test
    fun onePressThatFinishedTheSpellingNeverReachesTheText() {
        val field = Editors.direct("正文")
        val finger = finger(field)
        finger.harness.type("ni")
        finger.down()
        finger.toTheEdge()
        finger.hold(3_000)
        finger.up(300f)

        assertFalse(finger.harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun aRepeatThatEndsTheSpellingLeavesTheText() {
        val field = Editors.direct("正文")
        val finger = finger(field)
        finger.harness.type("nihao")
        finger.harness.engine.candidates().indexOfFirst { it.text == "你" }.let(finger.harness.keys::onCandidateSelected)
        finger.down()
        finger.hold(5_000)
        finger.slide(60f)
        finger.up(60f)

        assertFalse(finger.harness.engine.composing())
        assertEquals("正文", field.text)
    }

    @Test
    fun aScreenReaderCanClearFromTheDeleteKey() {
        val field = Editors.direct("一二三四五六")
        val finger = finger(field)
        finger.clearAction()()

        assertEquals("", field.text)
    }
}
