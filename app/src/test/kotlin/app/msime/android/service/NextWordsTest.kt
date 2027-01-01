/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import app.msime.android.R
import app.msime.android.editor.Editors
import app.msime.android.engine.prepareNextWords
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.KeyAction
import app.msime.android.settings.SettingKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val PLAIN = InputType.TYPE_CLASS_TEXT
private const val PASSWORD = PLAIN or InputType.TYPE_TEXT_VARIATION_PASSWORD

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NextWordsTest {
    private val editor = Editors.direct()
    private var harness = ServiceHarness(editor)
    private val row: CandidateView get() = harness.rootView.findViewById(R.id.next_words)
    private val toolbar: View get() = harness.rootView.findViewById(R.id.toolbar)

    private fun listed(): List<String> =
        if (row.visibility == View.VISIBLE) row.candidates.map { it.text } else emptyList()

    private fun settle(done: () -> Boolean) {
        var waited = 0
        while (!done() && waited++ < 250) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun write(spelling: String) {
        harness.type(spelling)
        harness.press(KeyAction.Space)
    }

    private fun hardware(code: Int) = harness.service.onKeyDown(code, KeyEvent(KeyEvent.ACTION_DOWN, code))

    private fun modelReady(): Boolean = harness.engine.prepareNextWords("")?.close() != null

    private fun writeBirthday(): List<String> {
        settle(::modelReady)
        write("shengri")
        settle { listed().isNotEmpty() }
        assertEquals("快乐", listed().firstOrNull())
        return listed()
    }

    private fun tapRow(atEnd: Boolean) {
        val root = harness.rootView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        row.draw(Canvas())
        val x = if (atEnd) row.width - 8f else 20f
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, down, action, x, row.height / 2f, 0)
            row.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun assertNothingComes() {
        repeat(20) {
            Thread.sleep(20)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(View.GONE, row.visibility)
        }
    }

    private fun copy(text: String) {
        val clipboard = application.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("", text))
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun assertToolbarBack() {
        settle { row.visibility != View.VISIBLE }
        assertEquals(emptyList<String>(), listed())
        assertEquals(View.VISIBLE, toolbar.visibility)
    }

    @Test
    fun aWordEnteredIsFollowedByWhatUsuallyComesNextInPlaceOfTheToolbar() {
        assertTrue("礼物" in writeBirthday())
        assertEquals(View.INVISIBLE, toolbar.visibility)
    }

    @Test
    fun tappingOneEntersItAndListsWhatFollowsThatOne() {
        val first = writeBirthday()
        tapRow(atEnd = false)
        assertEquals("快乐", harness.committed.last())
        settle { listed().isNotEmpty() && listed() != first }
        assertTrue(listed().isNotEmpty() && listed() != first)
    }

    @Test
    fun theSpaceKeyStillTypesASpace() {
        writeBirthday()
        harness.press(KeyAction.Space)
        assertEquals(" ", harness.committed.last())
        assertToolbarBack()
    }

    @Test
    fun typingOnPutsTheRealCandidatesThere() {
        writeBirthday()
        harness.type("n")
        assertEquals(emptyList<String>(), listed())
        assertTrue(harness.candidateBarShown())
    }

    @Test
    fun deletingMovingTheCursorAndClosingGiveTheToolbarBack() {
        writeBirthday()
        harness.press(KeyAction.Delete)
        assertToolbarBack()

        writeBirthday()
        harness.tapAt(0)
        assertToolbarBack()

        harness.tapAt(harness.screen.length)
        writeBirthday()
        harness.reportCursor()
        assertTrue(listed().isNotEmpty())
        tapRow(atEnd = true)
        assertToolbarBack()
    }

    @Test
    fun anotherFieldStartsWithTheToolbar() {
        writeBirthday()
        harness.enterField(PLAIN)
        assertToolbarBack()
    }

    @Test
    fun passwordFieldsAndFieldsThatAskForNoLearningListNothing() {
        writeBirthday()
        harness.enterField(PASSWORD)
        write("shengri")
        assertToolbarBack()
        harness.enterField(PLAIN, EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        write("shengri")
        assertToolbarBack()
    }

    @Test
    fun webAndMailAddressesListNothing() {
        writeBirthday()
        for (kind in listOf(InputType.TYPE_TEXT_VARIATION_URI, InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)) {
            harness.enterField(PLAIN or kind)
            harness.input.composed("生日")
            harness.refreshView()
            assertNothingComes()
        }
    }

    @Test
    fun aHardwareKeyboardListsThemTooUntilTheNextKey() {
        settle(::modelReady)
        "shengri".forEach { hardware(KeyEvent.KEYCODE_A + (it - 'a')) }
        hardware(KeyEvent.KEYCODE_SPACE)
        settle { listed().isNotEmpty() }
        assertEquals("快乐", listed().firstOrNull())
        hardware(KeyEvent.KEYCODE_SHIFT_LEFT)
        assertEquals(emptyList<String>(), listed())
    }

    @Test
    fun switchedOffItListsNothing() {
        writeBirthday()
        settingsPreferences().edit().putBoolean(SettingKeys.AndroidNextWords.STORAGE, false).commit()
        write("shengri")
        assertToolbarBack()
    }

    @Test
    fun textCopiedMeanwhileTakesThePlaceAlone() {
        writeBirthday()
        copy("甲")
        harness.refreshView()
        assertEquals(emptyList<String>(), listed())
        assertEquals(View.VISIBLE, harness.rootView.findViewById<View>(R.id.clip_offer).visibility)
        assertEquals(View.INVISIBLE, toolbar.visibility)
    }

    @Test
    fun textCopiedWhileSpellingKeepsThePlaceAfterAWordIsChosen() {
        writeBirthday()
        harness.type("shengri")
        copy("甲")
        harness.input.select(0)
        assertNothingComes()
        assertEquals(View.VISIBLE, harness.rootView.findViewById<View>(R.id.clip_offer).visibility)
    }

    @Test
    fun aWordPickedBeforeLeavingAFieldBringsNothingToTheNext() {
        writeBirthday()
        harness.type("shengrikuaile")
        harness.input.select(harness.engine.candidates().indexOfFirst { it.text == "生日" })
        assertTrue(harness.engine.composing())
        harness.service.onFinishInputView(true)
        editor.replace("")
        harness.enterField(PLAIN)
        assertNothingComes()
    }

    @Test
    fun aWordEnteredByPunctuationBringsNothingLater() {
        writeBirthday()
        harness.type("shengri")
        harness.press(KeyAction.Punctuation(','))
        harness.press(KeyAction.Delete)
        harness.press(KeyAction.NumberPage)
        assertNothingComes()
    }

    @Test
    fun lettersEnteredAsTypedLeaveTheToolbarAlone() {
        writeBirthday()
        harness.type("shengri")
        harness.press(KeyAction.Enter)
        assertEquals(View.VISIBLE, toolbar.visibility)
        assertNothingComes()
    }

    @Test
    fun whereTheTextCannotBeReadMovingTheCursorStillGivesTheToolbarBack() {
        harness.stop()
        harness = ServiceHarness(Editors.unreadable())
        writeBirthday()
        harness.reportCursor()
        assertTrue(listed().isNotEmpty())
        harness.tapAt(0)
        assertToolbarBack()
    }
}
