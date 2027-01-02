/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.InputType
import android.view.View
import android.view.accessibility.AccessibilityNodeProvider
import app.msime.android.R
import app.msime.android.editor.Framework
import app.msime.android.editor.TextEditorModel
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardView
import app.msime.android.settings.SettingKeys
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class ShiftCycleServiceTest {
    private val field = TextEditorModel(Framework.DIRECT, SENTENCES)

    private fun english(keeps: Boolean = false, capitalise: Boolean = false): ServiceHarness {
        settingsPreferences().edit()
            .putBoolean("english_mode", true)
            .putBoolean(SettingKeys.AndroidKeepUppercase.STORAGE, keeps)
            .putBoolean(SettingKeys.AndroidAutoCapitalize.STORAGE, capitalise)
            .commit()
        return ServiceHarness(field)
    }

    private fun ServiceHarness.shift(times: Int = 1) = repeat(times) { press(KeyAction.Shift) }

    private fun pause(millis: Long = 401) = ShadowSystemClock.advanceBy(Duration.ofMillis(millis))

    private fun ServiceHarness.written(word: String): String {
        val before = field.text.length
        type(word)
        press(KeyAction.Space)
        field.settle()
        return field.text.substring(before).trim()
    }

    private val ServiceHarness.keyboard: KeyboardView get() = keyboardView

    private fun ServiceHarness.shiftName(): String {
        val provider = keyboard.accessibilityNodeProvider
        val host = checkNotNull(provider.createAccessibilityNodeInfo(AccessibilityNodeProvider.HOST_VIEW_ID))
        val names = generateSequence(0) { it + 1 }.take(NODE_SEARCH_LIMIT)
            .mapNotNull { provider.createAccessibilityNodeInfo(it)?.contentDescription?.toString() }
            .take(host.childCount)
            .toList()
        val offered = listOf("上档", "上档，下一个字母大写", "上档，大写锁定")
        return names.single { it in offered }
    }

    private fun ServiceHarness.shiftFace(): Int {
        val view = keyboard
        view.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val faces = mutableListOf<Pair<RectF, Int>>()
        view.draw(object : Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)) {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                faces.add(RectF(rect) to paint.color)
            }
        })
        return faces.last { (rect, _) -> rect.left < 20f && rect.top > 100f && rect.top < 150f }.second
    }

    @Test
    fun aSlowSecondPressTakesTheCapitalBackInsteadOfLocking() {
        val keyboard = english()
        val off = keyboard.shiftFace()

        keyboard.shift()
        pause()
        keyboard.shift()

        assertEquals("上档", keyboard.shiftName())
        assertEquals(off, keyboard.shiftFace())
        assertEquals("abc", keyboard.written("abc"))
        pause()
        keyboard.shift()
        assertEquals("上档，下一个字母大写", keyboard.shiftName())
    }

    @Test
    fun aLetterBetweenTwoQuickPressesKeepsThemApart() {
        val keyboard = english()

        keyboard.shift()
        keyboard.type("a")
        keyboard.shift()

        assertEquals("上档，下一个字母大写", keyboard.shiftName())
    }

    @Test
    fun anyOtherKeyBetweenTwoQuickPressesKeepsThemApart() {
        for (between in listOf(KeyAction.Space, KeyAction.Punctuation(','), KeyAction.Delete)) {
            val keyboard = english()

            keyboard.shift()
            keyboard.press(between)
            keyboard.shift()

            assertEquals("$between", "上档", keyboard.shiftName())
        }
    }

    @Test
    fun aPressRightAfterChangingFieldsOrLanguagesIsTheFirstOne() {
        val changes = listOf<ServiceHarness.() -> Unit>(
            { enterField(SENTENCES) },
            {
                press(KeyAction.Language)
                press(KeyAction.Language)
            }
        )
        for (change in changes) {
            val keyboard = english()
            keyboard.shift()
            keyboard.change()
            keyboard.shift()
            assertEquals("上档，下一个字母大写", keyboard.shiftName())
        }
    }

    @Test
    fun twoPressesLockOnlyWithinFourHundredMilliseconds() {
        for ((gap, name) in listOf(400L to "上档，大写锁定", 401L to "上档")) {
            val keyboard = english()
            keyboard.shift()
            pause(gap)
            keyboard.shift()
            assertEquals(name, keyboard.shiftName())
        }
    }

    @Test
    fun takingACapitalBackLeavesTheNextSentenceItsOwn() {
        val keyboard = english(capitalise = true)
        keyboard.written("hi")
        keyboard.shift()
        pause()
        keyboard.shift()
        keyboard.press(KeyAction.Punctuation('.'))
        keyboard.press(KeyAction.Space)
        field.settle()

        assertEquals("There", keyboard.written("there"))
    }

    @Test
    fun aQuickPairOnALockOnlyOpensItAgain() {
        val keyboard = english()
        keyboard.shift(2)
        pause()

        keyboard.shift(2)

        assertEquals("上档，下一个字母大写", keyboard.shiftName())
    }

    @Test
    fun twoQuickPressesLockAndTheNextOneGoesBack() {
        val keyboard = english()
        val off = keyboard.shiftFace()

        keyboard.shift()
        assertEquals("上档，下一个字母大写", keyboard.shiftName())
        val once = keyboard.shiftFace()
        keyboard.shift()
        assertEquals("上档，大写锁定", keyboard.shiftName())
        val locked = keyboard.shiftFace()
        keyboard.shift()
        assertEquals("上档", keyboard.shiftName())

        assertNotEquals(off, once)
        assertEquals(once, locked)
        assertEquals(off, keyboard.shiftFace())
    }

    @Test
    fun oneCapitalGoesBackAfterALetter() {
        val keyboard = english()
        keyboard.shift()

        assertEquals("Abc", keyboard.written("abc"))
        assertEquals("上档", keyboard.shiftName())
    }

    @Test
    fun aLockStaysOverSeveralLetters() {
        val keyboard = english()
        keyboard.shift(2)

        assertEquals("ABC", keyboard.written("abc"))
        assertEquals("上档，大写锁定", keyboard.shiftName())
    }

    @Test
    fun aPressOnTheAutomaticCapitalCancelsItAndTheNextAsksForOne() {
        val keyboard = english(capitalise = true)
        assertEquals("上档，下一个字母大写", keyboard.shiftName())

        keyboard.shift()
        assertEquals("上档", keyboard.shiftName())
        pause()
        keyboard.shift()
        assertEquals("上档，下一个字母大写", keyboard.shiftName())
    }

    @Test
    fun aQuickPairOnTheAutomaticCapitalLocks() {
        val keyboard = english(capitalise = true)

        keyboard.shift(2)

        assertEquals("上档，大写锁定", keyboard.shiftName())
    }

    @Test
    fun whoKeptCapitalsBeforeLocksOnTheFirstPress() {
        val keyboard = english(keeps = true)
        keyboard.shift()

        assertEquals("上档，大写锁定", keyboard.shiftName())
        assertEquals("ABC", keyboard.written("abc"))
        keyboard.shift()
        assertEquals("abc", keyboard.written("abc"))
    }

    @Test
    fun whoKeptCapitalsUnlocksWithAQuickSecondPress() {
        val keyboard = english(keeps = true)

        keyboard.shift(2)

        assertEquals("上档", keyboard.shiftName())
    }

    @Test
    fun aLockDoesNotFollowIntoAnotherField() {
        val keyboard = english()
        keyboard.shift(2)

        keyboard.enterField(SENTENCES)
        keyboard.refreshView()

        assertEquals("上档", keyboard.shiftName())
    }

    @Test
    fun aLockDoesNotOutliveHidingTheKeyboard() {
        val keyboard = english()
        keyboard.shift(2)
        val info = keyboard.service.currentInputEditorInfo

        keyboard.service.onFinishInputView(false)
        keyboard.service.onStartInputView(info, false)
        keyboard.refreshView()

        assertEquals("上档", keyboard.shiftName())
    }

    @Test
    fun aLockDoesNotSurviveATripThroughChinese() {
        val keyboard = english()
        keyboard.shift(2)

        keyboard.press(KeyAction.Language)
        assertEquals("上档", keyboard.shiftName())
        keyboard.press(KeyAction.Language)

        assertEquals("上档", keyboard.shiftName())
        assertEquals("abc", keyboard.written("abc"))
    }

    @Test
    fun whoKeptCapitalsStaysLockedAcrossFieldsAndLanguages() {
        val keyboard = english(keeps = true)
        keyboard.shift()

        keyboard.enterField(SENTENCES)
        keyboard.press(KeyAction.Language)
        keyboard.press(KeyAction.Language)
        keyboard.refreshView()

        assertEquals("上档，大写锁定", keyboard.shiftName())
    }

    private companion object {
        const val NODE_SEARCH_LIMIT = 1_000_000
        const val SENTENCES = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
}
