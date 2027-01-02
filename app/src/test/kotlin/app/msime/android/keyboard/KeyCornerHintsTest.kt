/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.msime.android.R
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w390dp-h848dp-mdpi")
class KeyCornerHintsTest {
    private val context = RuntimeEnvironment.getApplication().also { it.setTheme(R.style.Theme_Msime) }

    private fun texts(layout: KeyboardLayout): List<String> {
        val view = KeyboardView(context)
        view.setLayout(layout)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val drawn = ArrayList<String>()
        view.draw(object : Canvas(Bitmap.createBitmap(390, view.measuredHeight, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        return drawn
    }

    private fun hide() {
        SettingsStore(context).setBool(SettingKeys.AndroidKeyCornerHints.STORAGE, false)
    }

    private fun digits(layout: KeyboardLayout) = texts(layout).filter { it.length == 1 && it[0].isDigit() }

    @Test
    fun letterKeysCarryTheirSymbolsByDefaultAndHideWhenAsked() {
        assertEquals(10, digits(KeyboardLayout.QWERTY).size)
        assertTrue("q" in texts(KeyboardLayout.QWERTY))

        hide()

        assertEquals(emptyList<String>(), digits(KeyboardLayout.QWERTY))
    }

    @Test
    fun theNineKeyKeepsItsNumbers() {
        val before = texts(KeyboardLayout.NINE_KEY)

        hide()

        assertEquals(before, texts(KeyboardLayout.NINE_KEY))
        assertTrue("$before", "2" in before && "9" in before)
    }

    @Test
    fun theShiftMarkHidesOnItsOwnAndWithTheOthers() {
        assertTrue("'" in texts(KeyboardLayout.QWERTY))

        SettingsStore(context).setBool(SettingKeys.AndroidShiftCornerHint.STORAGE, false)
        assertFalse("'" in texts(KeyboardLayout.QWERTY))
        assertEquals(10, digits(KeyboardLayout.QWERTY).size)

        SettingsStore(context).setBool(SettingKeys.AndroidShiftCornerHint.STORAGE, true)
        hide()
        assertFalse("'" in texts(KeyboardLayout.QWERTY))
    }
}
