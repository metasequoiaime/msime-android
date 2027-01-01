/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.msime.android.home.HomeActivity
import app.msime.android.theme.Design
import com.google.android.material.R as MaterialR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp")
class NoticeBarTest {
    private fun paintedFace(view: View): Int {
        val fills = mutableListOf<Paint>()
        view.background.setBounds(0, 0, 200, 100)
        view.background.draw(object : Canvas() {
            override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                if (paint.style != Paint.Style.STROKE) fills.add(Paint(paint))
            }
        })
        assertNull(fills.single().colorFilter)
        return fills.single().color
    }

    private fun brightnessOfAReadableBar(): Double {
        val screen = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        val anchor = screen.findViewById<View>(android.R.id.content)
        val bar = NoticeBar.make(anchor, "已换成经典样式", 1000).setAction("撤销") {}
        val face = paintedFace(bar.view)
        val text = bar.view.findViewById<TextView>(MaterialR.id.snackbar_text).currentTextColor
        val action = bar.view.findViewById<TextView>(MaterialR.id.snackbar_action).currentTextColor
        assertTrue(ColorUtils.calculateContrast(text, face) >= 4.5)
        assertTrue(ColorUtils.calculateContrast(action, face) >= 4.5)
        assertEquals(Design.colors(screen).surfaceContainerHighest, face)
        return ColorUtils.calculateLuminance(face)
    }

    @Test
    fun aLightPageGetsALightBar() = assertTrue(brightnessOfAReadableBar() > 0.5)

    @Test
    @Config(qualifiers = "+night")
    fun aDarkPageGetsADarkBar() = assertTrue(brightnessOfAReadableBar() < 0.1)
}
