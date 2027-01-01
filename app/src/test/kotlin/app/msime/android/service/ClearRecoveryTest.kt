/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import app.msime.android.R
import app.msime.android.editor.EditorModel
import app.msime.android.editor.Editors
import app.msime.android.editor.TextEditorModel
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SpokenNode
import app.msime.android.settings.ChineseScheme
import app.msime.android.theme.ThemeManager
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

private const val UNDO = "下滑撤回"
private const val CLEAR = "上滑清空"
private const val SPOKEN = "已清空，下滑删除键可撤回"
private const val HOLD = 450L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class ClearRecoveryTest {
    private class Finger(val harness: ServiceHarness) {
        private val view: KeyboardView = harness.keyboardView.also {
            it.measure(
                View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            it.layout(0, 0, it.measuredWidth, it.measuredHeight)
        }
        private val key = cell()

        val keyOnOverlay: RectF
            get() {
                val popup = harness.keyPopup
                val at = IntArray(2).also(view::getLocationOnScreen)
                return RectF(key).apply { offset(popup.toOverlayX(at[0].toFloat()), popup.toOverlayY(at[1].toFloat())) }
            }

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

        private fun send(action: Int, dx: Float, dy: Float) {
            val event = MotionEvent.obtain(0, 0, action, key.centerX() + dx, key.centerY() + dy, 0)
            view.onTouchEvent(event)
            event.recycle()
        }

        fun down() = send(MotionEvent.ACTION_DOWN, 0f, 0f)

        fun move(dy: Float, dx: Float = 0f) = send(MotionEvent.ACTION_MOVE, dx, dy)

        fun up(dx: Float = 0f) = send(MotionEvent.ACTION_UP, dx, 0f)

        fun hold(millis: Long = HOLD) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)

        fun swipe(dy: Float, dx: Float = 0f) {
            down()
            move(dy, dx)
            up()
            shadowOf(Looper.getMainLooper()).idle()
        }

        fun clear() = swipe(-60f)

        fun recover() = swipe(50f)

        @Suppress("UNCHECKED_CAST")
        fun actions(): List<Pair<String, () -> Unit>> {
            val method = KeyboardView::class.java.getDeclaredMethod("spokenKeys").also { it.isAccessible = true }
            val nodes = method.invoke(view) as List<SpokenNode>
            return nodes.map { it.actions }.single { actions -> actions.any { it.first == "清空" } }
        }
    }

    private fun later(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)

    private fun cleared(field: EditorModel, left: String = ""): Finger {
        val finger = Finger(ServiceHarness(editor = field))
        finger.clear()
        assertEquals(left, field.text)
        return finger
    }

    private fun views(view: View): List<View> = listOf(view) + children(view).flatMap { views(it) }

    private fun children(view: View): List<View> {
        val group = view as? ViewGroup ?: return emptyList()
        return (0 until group.childCount).map { group.getChildAt(it) }
    }

    private fun windows(finger: Finger): List<TextView> {
        val root = generateSequence<View>(finger.harness.keyboardView) { it.parent as? View }.last()
        return views(root.findViewById(R.id.popup_overlay)).filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE && (CLEAR in it.text || UNDO in it.text) }
    }

    private fun label(finger: Finger): String? = windows(finger).joinToString("\n") { it.text }.ifEmpty { null }

    private fun fill(finger: Finger): Int? =
        (windows(finger).firstOrNull()?.background as GradientDrawable?)?.color?.defaultColor

    private fun topOf(view: View): Int = (view.layoutParams as ViewGroup.MarginLayoutParams).topMargin

    private fun bottomOf(view: View): Int = topOf(view) + view.layoutParams.height

    private fun accent(finger: Finger): Int =
        ThemeManager.keyboardPalette(finger.harness.keyboardView.context).activeBackground

    private fun looked(finger: Finger): String? {
        finger.down()
        finger.hold()
        return label(finger).also { finger.up() }
    }

    @Test
    fun swipingDownPutsTheTextAndCursorBack() {
        val field = Editors.direct("abcdef", at = 2)
        val finger = cleared(field, left = "cdef")

        finger.recover()

        assertEquals("abcdef", field.text)
        finger.harness.press(KeyAction.Direct('0'))
        assertEquals("ab0cdef", field.text)
    }

    @Test
    fun aLongTextComesBackWhole() {
        val text = "甲".repeat(9000) + "乙".repeat(9000)
        val field = Editors.direct(text, at = 9000)
        val finger = cleared(field, left = "乙".repeat(9000))

        finger.recover()

        assertEquals(text, field.text)
    }

    @Test
    fun movingTheCursorGivesUpTheOldTextEvenWhenItComesBack() {
        val field = Editors.direct("abcdef", at = 2)
        val finger = cleared(field, left = "cdef")
        fun cursorAt(at: Int) {
            field.select(at, at)
            finger.harness.service.onUpdateSelection(at, at, at, at, -1, -1)
        }
        cursorAt(0)
        cursorAt(3)
        cursorAt(0)

        assertEquals(null, looked(finger))
        finger.recover()

        assertEquals("cdef", field.text)
    }

    @Test
    fun aTextTooLongToKeepIsClearedWithoutAnOffer() {
        val field = Editors.direct("字".repeat(70_000))
        val finger = cleared(field)

        assertEquals(null, looked(finger))
        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun theSpellingComesBackToo() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("nihao")
        val finger = Finger(harness)
        finger.clear()
        assertFalse(harness.engine.composing())

        finger.recover()

        assertTrue(harness.engine.composing())
        assertEquals("nihao", harness.engine.raw())
    }

    @Test
    fun clearingTheTextAfterTheSpellingKeepsBoth() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("nihao")
        val finger = Finger(harness)
        finger.clear()
        finger.clear()
        assertEquals("", field.text)

        finger.recover()

        assertEquals("nihao", harness.engine.raw())
        assertTrue(field.text, field.text.startsWith("正文"))
    }

    @Test
    fun aPartlyPickedLineComesBackWithoutLosingThePickedWords() {
        val field = Editors.direct("正文")
        val harness = ServiceHarness(editor = field)
        harness.type("nihaoshijie")
        harness.input.select(harness.engine.candidates().indexOfFirst { it.text == "你好" })
        val finger = Finger(harness)
        finger.clear()

        finger.recover()

        assertTrue(field.text.startsWith("正文你好"))
        assertEquals("shijie", harness.engine.raw())
    }

    private fun keepsNothing(inputType: Int, options: Int = 0) {
        val field = Editors.direct("secret")
        val harness = ServiceHarness(editor = field)
        harness.enterField(inputType, options)
        val finger = Finger(harness)
        finger.clear()
        assertEquals("", field.text)
        assertEquals(null, looked(finger))
        assertTrue(finger.actions().none { it.first == "下滑撤回" })

        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun aPasswordFieldKeepsNothing() = keepsNothing(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

    @Test
    fun aFieldThatAsksForPrivacyKeepsNothing() =
        keepsNothing(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)

    @Test
    fun anotherBoxOfTheSamePageGivesUpTheOldText() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        val next = EditorInfo().also {
            it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        }

        finger.harness.service.onStartInput(next, true)
        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun aTextTheFieldRefusesIsKeptForAnotherTry() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.harness.refusesCommits = true
        finger.recover()
        assertEquals("", field.text)

        finger.harness.refusesCommits = false
        finger.recover()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun aTextThatNeverArrivesIsKeptForAnotherTry() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.harness.swallowsCommits = true
        finger.recover()

        finger.harness.swallowsCommits = false
        finger.recover()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun typingGivesUpTheOldText() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.harness.press(KeyAction.Direct('1'))
        finger.harness.press(KeyAction.Delete)

        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun anotherFieldGivesUpTheOldText() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.harness.enterField(InputType.TYPE_CLASS_TEXT)
        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun hidingTheKeyboardGivesUpTheOldText() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.harness.service.onFinishInputView(false)
        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun theOldTextIsKeptHoweverLongNothingElseHappens() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        later(600_000)

        finger.recover()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun aSwipeTooSlantedToCountRecoversNothing() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.swipe(32f, dx = 40f)

        assertEquals("", field.text)
    }

    @Test
    fun withNothingToRecoverASwipeDownChangesNothing() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))

        finger.recover()

        assertEquals("abcdef", field.text)
    }

    @Test
    fun nothingPopsUpAfterAClear() {
        val finger = cleared(Editors.direct("abcdef"))

        assertEquals(null, label(finger))
        later(1_000)
        assertEquals(null, label(finger))
    }

    @Test
    fun holdingDeleteShowsOnlyTheUndoLineAndLettingGoChangesNothing() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.down()
        assertEquals(null, label(finger))
        finger.hold()
        assertEquals(UNDO, label(finger))
        finger.hold(5_000)
        assertEquals(UNDO, label(finger))
        finger.up()

        assertEquals(null, label(finger))
        assertEquals("", field.text)
        finger.recover()
        assertEquals("abcdef", field.text)
    }

    @Test
    fun slidingDownAfterTheHoldColoursTheWindowAndReleaseUndoes() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.down()
        finger.hold()
        val plain = fill(finger)

        finger.move(11f)
        assertEquals(plain, fill(finger))
        finger.move(13f)
        assertEquals(accent(finger), fill(finger))
        finger.move(9f)
        assertEquals(accent(finger), fill(finger))
        finger.up()

        assertEquals("abcdef", field.text)
        assertEquals(null, label(finger))
    }

    @Test
    fun slidingBackBeforeLettingGoUndoesNothing() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.down()
        finger.hold()
        val plain = fill(finger)
        finger.move(30f)
        finger.move(4f)
        assertEquals(plain, fill(finger))
        finger.up()

        assertEquals("", field.text)
        assertEquals(UNDO, looked(finger))
    }

    @Test
    fun slidingDownWithoutHoldingOpensTheWindowFirst() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.down()
        finger.move(14f)
        assertEquals(UNDO, label(finger))
        finger.hold(3_000)
        finger.up()
        assertEquals("", field.text)

        finger.down()
        finger.move(14f)
        val plain = fill(finger)
        finger.move(35f)
        assertEquals(plain, fill(finger))
        finger.move(37f)
        assertEquals(accent(finger), fill(finger))
        finger.move(26f)
        assertEquals(accent(finger), fill(finger))
        finger.move(22f)
        assertEquals(plain, fill(finger))
        finger.move(40f)
        finger.up()

        assertEquals("abcdef", field.text)
    }

    private fun spellingClearedAfter(text: String): Pair<EditorModel, Finger> {
        val field = Editors.direct(text)
        val harness = ServiceHarness(editor = field)
        harness.type("nihao")
        val finger = Finger(harness)
        finger.clear()
        assertFalse(harness.engine.composing())
        return field to finger
    }

    @Test
    fun withTextBeforeTheCursorBothDirectionsAreOffered() {
        val (field, finger) = spellingClearedAfter("正文")

        assertEquals("$CLEAR\n$UNDO", looked(finger))
        assertEquals("正文", field.text)
        assertFalse(finger.harness.engine.composing())

        finger.down()
        finger.hold()
        finger.move(30f)
        assertEquals(UNDO, label(finger))
        finger.up()
        assertEquals("nihao", finger.harness.engine.raw())
    }

    @Test
    fun theUndoWindowSitsBelowTheKeyAndTheClearWindowAboveIt() {
        val (_, finger) = spellingClearedAfter("正文")
        finger.down()
        finger.hold()

        val (clear, undo) = windows(finger)
        assertEquals(CLEAR, clear.text.toString())
        assertEquals(UNDO, undo.text.toString())
        assertTrue(bottomOf(clear) <= finger.keyOnOverlay.top)
        assertTrue(topOf(undo) >= finger.keyOnOverlay.bottom)
        finger.up()
    }

    @Test
    fun aDeleteKeyOnTheLastRowHasTheUndoWindowBesideIt() {
        settingsPreferences().edit().putInt("chinese_scheme", ChineseScheme.ZHUYIN.stored).commit()
        val finger = cleared(Editors.direct("abcdef"))
        val overlay = finger.harness.rootView.findViewById<View>(R.id.popup_overlay)
        overlay.layout(0, 0, 411, finger.keyOnOverlay.bottom.toInt() + 5)
        finger.down()
        finger.hold()

        val spot = windows(finger).single().layoutParams as ViewGroup.MarginLayoutParams
        assertTrue(spot.leftMargin + spot.width <= finger.keyOnOverlay.left)
        finger.up()
    }

    @Test
    fun theUndoWindowAloneStillSitsBelowTheKey() {
        val finger = cleared(Editors.direct("abcdef"))
        finger.down()
        finger.move(14f)

        assertTrue(topOf(windows(finger).single()) >= finger.keyOnOverlay.bottom)
        finger.move(40f)
        assertTrue(topOf(windows(finger).single()) >= finger.keyOnOverlay.bottom)
        finger.up()
    }

    @Test
    fun slidingUpFromTheUndoWindowStillClears() {
        val (field, finger) = spellingClearedAfter("正文")

        finger.down()
        finger.hold()
        finger.move(-20f)
        assertEquals(CLEAR, label(finger))
        finger.up()

        assertEquals("", field.text)
    }

    @Test
    fun holdingOnWithTextBeforeTheCursorOpensTheRulerAndDropsTheUndoLine() {
        val (field, finger) = spellingClearedAfter("春夏秋冬山川湖海")

        finger.down()
        finger.hold(HOLD)
        assertEquals("春夏秋冬山川湖海", field.text)
        finger.hold(1_000)
        assertEquals("春夏秋冬山川湖海", field.text)
        assertEquals(CLEAR, label(finger))
        finger.move(0f, -60f)
        assertTrue(field.text, field.text.length < 8)
        assertEquals(null, label(finger))
        finger.up(-60f)
        later(100)

        assertEquals(CLEAR, looked(finger))
    }

    @Test
    fun typingLeavesNoUndoWindow() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        finger.harness.press(KeyAction.Direct('1'))
        later(100)

        assertEquals(CLEAR, looked(finger))
    }

    private fun gives(field: EditorModel, finger: Finger, after: String) {
        finger.recover()
        assertEquals(after, field.text)
    }

    @Test
    fun aShortDeleteOnTheEmptiedFieldAndShiftLeaveTheUndo() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)

        finger.down()
        finger.up()
        finger.harness.press(KeyAction.Delete)
        finger.harness.press(KeyAction.Shift)
        finger.harness.press(KeyAction.Shift)
        later(300_000)

        gives(field, finger, "abcdef")
    }

    @Test
    fun movingTheCursorWithTheSpaceBarGivesUpTheUndo() {
        val (_, finger) = spellingClearedAfter("正文")

        finger.harness.press(KeyAction.Space, KeyboardLayouts.ACTION_SWIPE_LEFT)
        later(100)

        assertEquals(CLEAR, looked(finger))
    }

    @Test
    fun itIsUndoneOnlyOnce() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        gives(field, finger, "abcdef")
        later(100)

        assertEquals(CLEAR, looked(finger))
    }

    @Test
    fun aRulerThatDeletedNothingLeavesTheUndo() {
        val (_, finger) = spellingClearedAfter("春夏秋冬山川湖海")
        finger.down()
        finger.hold(HOLD)
        finger.hold(1_000)
        finger.up()
        later(100)

        assertEquals("$CLEAR\n$UNDO", looked(finger))
    }

    @Test
    fun whatSlidingRemovedCannotBeUndone() {
        val field = Editors.direct("春夏秋冬山川湖海")
        val finger = Finger(ServiceHarness(editor = field))
        erasedBySliding(finger)
        assertTrue(field.text, field.text.length in 1..7)

        assertEquals(CLEAR, looked(finger))
    }

    @Test
    fun slidingBackLeavesTheClearWindowForTheNextPress() {
        val field = Editors.direct("春夏秋冬山川湖海")
        val finger = Finger(ServiceHarness(editor = field))
        finger.down()
        finger.hold()
        finger.move(0f, -60f)
        finger.move(0f)
        finger.up()
        later(100)
        assertEquals("春夏秋冬山川湖海", field.text)

        assertEquals(CLEAR, looked(finger))
    }

    @Test
    fun clearingAfterSlidingGivesBackOnlyWhatTheClearTook() {
        val field = Editors.direct("春".repeat(200))
        val finger = Finger(ServiceHarness(editor = field))
        erasedBySliding(finger)
        val left = field.text
        finger.clear()
        later(100)
        assertEquals("", field.text)

        gives(field, finger, left)
        assertTrue(left.length in 1..199)
    }

    private fun erasedBySliding(finger: Finger) {
        finger.down()
        finger.hold()
        finger.move(0f, -60f)
        finger.up(-60f)
        later(100)
    }

    private fun readsOf(harness: ServiceHarness) = harness.traffic.filter { it.startsWith("read ") }

    private fun after(harness: ServiceHarness, call: String) =
        harness.traffic.drop(harness.traffic.indexOfFirst { it == call } + 1).filter { it.startsWith("read ") }

    private fun releasedAfterSliding(finger: Finger) {
        finger.down()
        finger.move(-60f)
        finger.harness.traffic.clear()
        finger.up()
    }

    @Test
    fun lettingGoReadsAtMostThreeTimesAndNeverAfterTheDelete() {
        val field = Editors.direct("甲".repeat(30_000))
        val finger = Finger(ServiceHarness(editor = field))

        releasedAfterSliding(finger)

        assertEquals("", field.text)
        assertTrue(finger.harness.traffic.toString(), readsOf(finger.harness).size <= 3)
        assertEquals(emptyList<String>(), after(finger.harness, "write delete"))
    }

    private fun armed(finger: Finger) {
        finger.down()
        finger.move(-60f)
        finger.hold(1)
        finger.harness.traffic.clear()
    }

    @Test
    fun onceTheTextWasReadWhileTheWindowTurnedRedLettingGoOnlyGlancesAtTheCursor() {
        val field = Editors.direct("甲".repeat(30_000))
        val finger = Finger(ServiceHarness(editor = field))
        armed(finger)

        finger.up()

        assertEquals("", field.text)
        assertEquals(listOf("read before"), readsOf(finger.harness))
        finger.recover()
        assertEquals("甲".repeat(30_000), field.text)
    }

    @Test
    fun textTheApplicationAddsAfterTheReadIsReadAgain() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        armed(finger)
        field.connection.commitText("gh", 1)
        finger.harness.reportCursor()

        finger.up()

        assertEquals("", field.text)
        finger.recover()
        assertEquals("abcdefgh", field.text)
    }

    private fun replace(field: TextEditorModel, text: String) {
        field.connection.setSelection(0, field.text.length)
        field.connection.commitText(text, 1)
    }

    @Test
    fun aFieldTheApplicationEmptiedBeforeLettingGoIsLeftAloneAndNothingIsOfferedBack() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        armed(finger)
        replace(field, "")

        finger.up()
        finger.recover()

        assertEquals("", field.text)
    }

    @Test
    fun textSwappedUnderTheFingerIsWhatComesBack() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        armed(finger)
        replace(field, "uvwxyz")

        finger.up()
        assertEquals("", field.text)
        finger.recover()

        assertEquals("uvwxyz", field.text)
    }

    @Test
    fun slidingBackThrowsTheEarlyReadAway() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        armed(finger)
        finger.move(0f)
        finger.up()
        assertEquals("abcdef", field.text)
        replace(field, "ghabcdef")

        finger.clear()
        finger.recover()

        assertEquals("ghabcdef", field.text)
    }

    @Test
    fun theScreenReaderActionReadsNoMoreThanTheGesture() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        val clear = finger.actions().single { it.first == "清空" }.second
        finger.harness.traffic.clear()

        clear()

        assertEquals("", field.text)
        assertTrue(finger.harness.traffic.toString(), readsOf(finger.harness).size <= 3)
        assertEquals(emptyList<String>(), after(finger.harness, "write delete"))
    }

    @Test
    fun aFieldThatHandsOutItsTextInPiecesIsStillEmptiedAndGivenBackWhole() {
        val text = "甲".repeat(9000) + "乙".repeat(9000)
        val field = Editors.direct(text)
        val harness = ServiceHarness(editor = field)
        harness.longestRead = 4096
        val finger = Finger(harness)

        finger.clear()
        harness.reportCursor()
        later(2_000)

        assertEquals("", field.text)
        finger.recover()
        later(100)
        assertEquals(text, field.text)
    }

    @Test
    fun whatIsTypedRightAfterClearingIsNeverSweptAway() {
        val field = Editors.direct("甲".repeat(9000))
        val harness = ServiceHarness(editor = field)
        harness.longestRead = 4096
        val finger = Finger(harness)
        finger.clear()

        harness.press(KeyAction.Direct('1'))
        later(2_000)

        assertEquals("甲".repeat(9000 - 4096) + "1", field.text)
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun movingTheCursorBeforeTheFollowUpLeavesTheRestAlone() {
        val field = Editors.direct("甲".repeat(9000) + "尾")
        field.select(9000, 9000)
        val harness = ServiceHarness(editor = field)
        harness.longestRead = 4096
        val finger = Finger(harness)
        finger.clear()

        harness.tapAt(100)
        later(2_000)

        assertEquals(9000 - 4096 + 1, field.text.length)
        assertEquals(null, ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun anotherFieldBeforeTheFollowUpLeavesTheRestAlone() {
        val field = Editors.direct("甲".repeat(9000))
        val harness = ServiceHarness(editor = field)
        harness.longestRead = 4096
        val finger = Finger(harness)
        finger.clear()

        harness.enterField(InputType.TYPE_CLASS_TEXT)
        later(2_000)

        assertEquals(9000 - 4096, field.text.length)
    }

    @Test
    fun aFieldThatIgnoresTheDeleteSaysSoLaterAndOffersNoUndo() {
        val field = Editors.direct("abcdef")
        val harness = ServiceHarness(editor = field)
        harness.ignoresDeletes = true
        val finger = Finger(harness)

        finger.clear()
        assertEquals(null, ShadowToast.getTextOfLatestToast())
        later(2_000)

        assertEquals("没能全部清空", ShadowToast.getTextOfLatestToast())
        assertEquals("abcdef", field.text)
        assertTrue(finger.actions().none { it.first == "下滑撤回" })
    }

    @Test
    fun puttingTheTextBackDoesNotWaitForTheFieldAfterwards() {
        val field = Editors.direct("甲".repeat(30_000))
        val finger = cleared(field)
        later(100)
        finger.down()
        finger.move(50f)
        finger.harness.traffic.clear()

        finger.up()

        assertEquals("甲".repeat(30_000), field.text)
        assertTrue(finger.harness.traffic.toString(), readsOf(finger.harness).size <= 3)
        assertEquals(emptyList<String>(), after(finger.harness, "write commit"))
    }

    @Test
    fun clearingAnEmptiedFieldAgainKeepsTheUndo() {
        val field = Editors.direct("abcdef")
        val finger = cleared(field)
        later(100)

        finger.actions().single { it.first == "清空" }.second()
        finger.recover()

        assertEquals("abcdef", field.text)
    }

    private val app get() = RuntimeEnvironment.getApplication()

    private fun announcements(view: View): List<String> {
        shadowOf(app.getSystemService(AccessibilityManager::class.java)).setEnabled(true)
        val heard = mutableListOf<String>()
        (view.parent as View).accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onRequestSendAccessibilityEvent(
                host: ViewGroup,
                child: View,
                event: AccessibilityEvent
            ): Boolean {
                if (event.eventType == AccessibilityEvent.TYPE_ANNOUNCEMENT) heard.add(event.text.joinToString(""))
                return false
            }
        }
        return heard
    }

    @Test
    fun aScreenReaderHearsOfTheUndoAndCanRunIt() {
        val field = Editors.direct("abcdef")
        val finger = Finger(ServiceHarness(editor = field))
        val heard = announcements(finger.harness.keyboardView)
        assertEquals(listOf("清空"), finger.actions().map { it.first })

        finger.actions().single { it.first == "清空" }.second()
        later(100)
        assertTrue(heard.toString(), SPOKEN in heard)

        finger.actions().single { it.first == "下滑撤回" }.second()
        later(100)
        assertEquals("abcdef", field.text)
        assertEquals(listOf("清空"), finger.actions().map { it.first })
    }
}
