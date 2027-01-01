/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.app.Dialog
import android.content.ComponentName
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ScrollView
import android.widget.TextView
import app.msime.android.core.MsimeEngine
import app.msime.android.home.PickerRecorder
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val OTHER = "com.example.other"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class KeyboardPickerTest {
    private val application = RuntimeEnvironment.getApplication()
    private val keyboard = ServiceHarness().also { it.attach() }

    @Before
    fun enableTwoKeyboards() {
        val manager = application.getSystemService(InputMethodManager::class.java)
        shadowOf(manager).setEnabledInputMethodInfoList(
            listOf(
                InputMethodInfo(application.packageName, "Service", "水杉", null),
                InputMethodInfo(OTHER, "Service", "另一个", null)
            )
        )
    }

    private fun views(view: View): List<View> = listOf(view) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    private fun open(): Dialog {
        keyboard.pickLanguage("其他输入法")
        return ShadowDialog.getLatestDialog().also { assertTrue(it.isShowing) }
    }

    private fun Dialog.words() =
        views(window!!.decorView).filterIsInstance<TextView>().map { it.text.toString() }.filter { it.isNotEmpty() }

    private fun Dialog.surroundings() =
        window!!.decorView.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup

    private fun Dialog.row(name: String): View {
        val label = views(window!!.decorView).filterIsInstance<TextView>().first { it.text.toString() == name }
        return generateSequence<View>(label) { it.parent as? View }.first { it.hasOnClickListeners() }
    }

    @Test
    fun otherKeyboardsOpenACardInTheMiddleListingTheEnabledOnes() {
        val dialog = open()

        assertEquals(listOf("切换输入法", "水杉", "另一个", "管理输入法"), dialog.words())
        assertTrue(dialog.row("水杉").isSelected)
        assertFalse(dialog.row("另一个").isSelected)
        assertEquals(64, dialog.row("另一个").minimumHeight)
        val spot = dialog.surroundings().getChildAt(0).layoutParams as FrameLayout.LayoutParams
        assertEquals(Gravity.CENTER, spot.gravity)
        assertEquals(300, spot.width)
        val place = dialog.window!!.attributes
        assertEquals(0, place.fitInsetsTypes)
        assertEquals(
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS,
            place.layoutInDisplayCutoutMode
        )
        assertTrue(place.flags and WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN != 0)
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG, place.type)
        assertTrue(place.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
    }

    private fun laidOut(others: Int, screen: Int = 891, ownLast: Boolean = false): ScrollView {
        val manager = application.getSystemService(InputMethodManager::class.java)
        val methods = listOf(InputMethodInfo(application.packageName, "Service", "水杉", null)) +
            (1..others).map { InputMethodInfo("$OTHER$it", "Service", "另一个$it", null) }
        shadowOf(manager).setEnabledInputMethodInfoList(if (ownLast) methods.reversed() else methods)
        val dialog = open()
        val whole = dialog.surroundings()
        whole.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(screen, View.MeasureSpec.EXACTLY)
        )
        whole.layout(0, 0, 411, screen)
        val list = views(whole).filterIsInstance<ScrollView>().single()
        assertTrue("管理输入法" in dialog.words())
        val card = whole.getChildAt(0)
        assertTrue(card.top >= 48 && card.bottom <= screen - 48)
        return list
    }

    private fun listHeight(others: Int, screen: Int = 891): Pair<Int, Int> {
        val list = laidOut(others, screen)
        return list.height to list.getChildAt(0).height
    }

    @Test
    fun theKeyboardInUseIsInSightEvenWhenItComesLast() {
        val list = laidOut(others = 6, ownLast = true)
        val own = views(list).single { it.isSelected && it.hasOnClickListeners() }

        assertTrue(own.top >= list.scrollY && own.bottom <= list.scrollY + list.height)
        assertEquals(0, laidOut(others = 6).scrollY)
    }

    @Test
    fun atMostFourKeyboardsShowAndTheRestScroll() {
        val (two, allOfTwo) = listHeight(others = 1)
        assertEquals(allOfTwo, two)
        val (four, allOfFour) = listHeight(others = 3)
        assertEquals(allOfFour, four)
        val (seen, all) = listHeight(others = 6)
        assertEquals(four, seen)
        assertTrue(all > seen)
    }

    @Test
    fun aShortScreenShrinksTheListInsteadOfPushingTheCardOut() {
        val (seen, all) = listHeight(others = 3, screen = 360)

        assertTrue(seen in 1 until all)
    }

    @Test
    @Config(shadows = [SwitchRecorder::class])
    fun aKeyboardIsSwitchedToUnlessItIsTheOneInUse() {
        SwitchRecorder.switched.clear()
        for (name in listOf("水杉", "另一个")) {
            val dialog = open()
            dialog.row(name).performClick()
            assertFalse(dialog.isShowing)
        }

        assertEquals(listOf(ComponentName(OTHER, "Service").flattenToShortString()), SwitchRecorder.switched)
    }

    @Test
    @Config(shadows = [SwitchRecorder::class, PickerRecorder::class])
    fun aKeyboardThatIsGoneLeavesTheChoiceToTheSystemList() {
        val before = PickerRecorder.shown
        SwitchRecorder.missing = true
        try {
            open().row("另一个").performClick()
        } finally {
            SwitchRecorder.missing = false
        }

        assertEquals(before + 1, PickerRecorder.shown)
    }

    @Test
    fun pickingTheLanguageInUseKeepsTheSpelling() {
        keyboard.type("ni")
        keyboard.pickLanguage("中文")

        assertEquals("ni", keyboard.engine.raw())
        assertEquals(MsimeEngine.MODE_CHINESE, keyboard.languageMode)
    }

    @Test
    fun managingKeyboardsOpensTheSystemSettings() {
        open().row("管理输入法").performClick()

        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, shadowOf(application).nextStartedActivity.action)
    }

    @Test
    fun leavingTheCardKeepsTheLanguageAndTheSpelling() {
        keyboard.type("ni")
        val touched = open()
        touched.surroundings().performClick()
        assertFalse(touched.isShowing)

        val backed = open()
        assertTrue(keyboard.service.onKeyDown(KeyEvent.KEYCODE_BACK, null))
        assertFalse(backed.isShowing)

        assertEquals(MsimeEngine.MODE_CHINESE, keyboard.languageMode)
        assertEquals("ni", keyboard.engine.raw())
    }

    @Test
    fun movingToAnotherFieldOrHidingTheKeyboardPutsTheCardAway() {
        val moved = open()
        keyboard.service.onStartInputView(keyboard.service.currentInputEditorInfo, false)
        assertFalse(moved.isShowing)

        val hidden = open()
        keyboard.service.onFinishInputView(false)
        assertFalse(hidden.isShowing)
    }

    @Test
    fun holdingTheLanguageKeyOnlyOpensTheSmallMenu() {
        val before = ShadowDialog.getShownDialogs().size
        keyboard.press(KeyAction.Language, KeyboardLayouts.ACTION_LONG_PRESS)

        assertEquals(listOf("中文", "日文", "英文", "其他输入法"), keyboard.menu())
        assertEquals(before, ShadowDialog.getShownDialogs().size)
    }
}
