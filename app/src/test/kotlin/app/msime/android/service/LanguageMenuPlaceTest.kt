/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import app.msime.android.R
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class LanguageMenuPlaceTest {
    private fun keyboard() = ServiceHarness().also {
        it.rootView.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(891, View.MeasureSpec.AT_MOST)
        )
        it.rootView.layout(0, 0, it.rootView.measuredWidth, it.rootView.measuredHeight)
    }

    private fun globe(keyboard: ServiceHarness): Rect {
        val view = keyboard.keyboardView
        val rows = KeyboardView::class.java.getDeclaredField("rows").also { it.isAccessible = true }.get(view)
        val key = (rows as List<*>).flatMap { it as List<*> }
            .first { (it as KeyboardLayouts.Key).action == KeyAction.Language }
        val find = KeyboardView::class.java.getDeclaredMethod("findRect", KeyboardLayouts.Key::class.java)
        val face = find.also { it.isAccessible = true }.invoke(view, key) as RectF
        val at = IntArray(2).also(view::getLocationOnScreen)
        face.offset(
            keyboard.keyPopup.toOverlayX(at[0].toFloat()),
            keyboard.keyPopup.toOverlayY(at[1].toFloat())
        )
        return Rect().also(face::round)
    }

    private fun menu(keyboard: ServiceHarness): Rect {
        keyboard.press(KeyAction.Language, KeyboardLayouts.ACTION_LONG_PRESS)
        val overlay = keyboard.rootView.findViewById<ViewGroup>(R.id.popup_overlay)
        val menu = (overlay.getChildAt(overlay.childCount - 1) as ViewGroup).getChildAt(0)
        val spot = menu.layoutParams as ViewGroup.MarginLayoutParams
        return Rect(
            spot.leftMargin,
            spot.topMargin,
            spot.leftMargin + menu.measuredWidth,
            spot.topMargin + spot.height
        )
    }

    @Test
    fun theLowerLeftCornerOfTheMenuMeetsTheUpperRightCornerOfTheGlobe() {
        val keyboard = keyboard()
        val globe = globe(keyboard)
        val menu = menu(keyboard)

        assertEquals(globe.right to globe.top, menu.left to menu.bottom)
        assertEquals(120 to 4 * 40 + 8, menu.width() to menu.height())
    }

    @Test
    fun aGlobeNearTheRightEdgeHasTheMenuOnItsOtherSide() {
        settingsPreferences().edit().putInt("keyboard_type", SettingsStore.KEYBOARD_9).commit()
        val keyboard = keyboard()
        val globe = globe(keyboard)
        val menu = menu(keyboard)

        assertEquals(globe.left to globe.top, menu.right to menu.bottom)
    }
}
