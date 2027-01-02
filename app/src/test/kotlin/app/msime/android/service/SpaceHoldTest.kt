/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.msime.android.R
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SpaceHoldTest {
    private fun ServiceHarness.holdSpace() = touch(KeyAction.Space, held = true)

    private fun ServiceHarness.touch(wanted: KeyAction, held: Boolean = false) {
        val keyboard = keyboardView
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        fun field(name: String) =
            KeyboardView::class.java.getDeclaredField(name).also { it.isAccessible = true }.get(keyboard) as List<*>
        val rows = field("rows").map { it as List<*> }
        val row = rows.indexOfFirst { line -> line.any { (it as KeyboardLayouts.Key).action == wanted } }
        val column = rows[row].indexOfFirst { (it as KeyboardLayouts.Key).action == wanted }
        val cell = (field("keyRects")[row] as List<*>)[column] as RectF
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 0, action, cell.centerX(), cell.centerY(), 0)
            keyboard.onTouchEvent(event)
            event.recycle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(if (held) 1000 else 50))
        }
    }

    @Test
    fun holdingSpaceWithoutVoiceTypesNothing() {
        val harness = ServiceHarness()
        harness.holdSpace()
        assertEquals(emptyList<String>(), harness.menu())
        assertEquals(emptyList<String>(), harness.committed)
    }

    @Test
    fun withTheCursorSlideOffAHeldSpaceIsStillASpace() {
        settingsPreferences().edit().putBoolean("space_swipe_cursor", false).commit()
        val harness = ServiceHarness()
        harness.holdSpace()
        assertEquals(listOf(" "), harness.committed)
    }

    @Test
    fun holdingSpaceWhileComposingKeepsTheSpelling() {
        val harness = ServiceHarness()
        harness.type("ni")
        harness.holdSpace()
        assertEquals(emptyList<String>(), harness.committed)
        assertEquals("ni", harness.engine.raw())
    }

    private fun ServiceHarness.says(text: String): Boolean {
        fun found(view: View): Boolean {
            if (view.visibility != View.VISIBLE) return false
            if (view is TextView && view.text.toString() == text) return true
            return view is ViewGroup && (0 until view.childCount).any { found(view.getChildAt(it)) }
        }
        return found(rootView)
    }

    @Test
    fun theVoiceHintStaysAfterTheHoldAndTheNextKeyClosesItAndStillWorks() {
        val hint = application.getString(R.string.voice_not_set_up)
        val keys = listOf(
            KeyAction.Letter('n'),
            KeyAction.Punctuation(','),
            KeyAction.Space,
            KeyAction.Delete,
            KeyAction.Enter
        )
        for (key in keys) {
            val harness = ServiceHarness()
            harness.holdSpace()
            assertEquals("$key", true, harness.says(hint))
            assertEquals("$key", emptyList<String>(), harness.committed)
            val before = harness.edits.toList()

            harness.touch(key)

            assertEquals("$key", false, harness.says(hint))
            val typed = if (key is KeyAction.Letter) harness.engine.composing() else harness.edits != before
            assertEquals("$key", true, typed)
        }
    }

    @Test
    fun theFunctionMenuStillOffersTheEverydayPanels() {
        val harness = ServiceHarness()
        harness.openMenuPanel()
        val texts = mutableListOf<String>()
        fun walk(view: View) {
            if (view is TextView) texts.add(view.text.toString())
            if (view is ViewGroup) for (i in 0 until view.childCount) walk(view.getChildAt(i))
        }
        walk(harness.menuPanel)
        for (label in listOf(
            R.string.chrome_clipboard,
            R.string.chrome_emoji,
            R.string.chrome_symbols,
            R.string.chrome_settings
        )) {
            val wanted = application.getString(label)
            assertEquals(wanted, true, wanted in texts)
        }
    }
}
