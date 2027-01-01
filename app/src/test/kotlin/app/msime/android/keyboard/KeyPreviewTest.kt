/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import app.msime.android.R
import app.msime.android.panels.PopupLayer
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-mdpi")
class KeyPreviewTest {
    private val context = RuntimeEnvironment.getApplication().also { it.setTheme(R.style.Theme_Msime) }
    private val root = LayoutInflater.from(context).inflate(R.layout.ime_input, null) as FrameLayout
    private val overlay = root.findViewById<PopupLayer>(R.id.popup_overlay)

    private fun preview(key: RectF): FrameLayout.LayoutParams {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(891, View.MeasureSpec.AT_MOST)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        KeyPopup(overlay).showPreview(key, "q")
        return overlay.getChildAt(overlay.childCount - 1).layoutParams as FrameLayout.LayoutParams
    }

    @Test
    fun thePreviewIsLargerThanItsKeyAndWhollyAboveIt() {
        for (key in listOf(RectF(5f, 56f, 40f, 100f), RectF(370f, 180f, 406f, 224f))) {
            val shown = preview(key)

            assertTrue(shown.width > key.width() + 10)
            assertTrue(shown.height > key.height())
            assertTrue(shown.topMargin >= 0 && shown.leftMargin >= 0)
            assertTrue(shown.leftMargin + shown.width <= 411)
            assertTrue(shown.topMargin + shown.height <= key.top)
        }
    }

    @Test
    fun onlyTheLetterIsDrawnWithoutTheSymbolInItsCorner() {
        val keyboard = KeyboardView(context)
        keyboard.setKeyPopup(KeyPopup(overlay))
        keyboard.setLayout(KeyboardLayout.QWERTY)
        keyboard.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keyboard.layout(0, 0, keyboard.measuredWidth, keyboard.measuredHeight)
        val before = overlay.childCount
        val press = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 20f, 20f, 0)
        keyboard.onTouchEvent(press)
        press.recycle()
        ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS)
        assertEquals(before + 1, overlay.childCount)

        val drawn = ArrayList<String>()
        val bubble = overlay.getChildAt(before)
        bubble.layout(0, 0, 60, 60)
        bubble.draw(object : Canvas(Bitmap.createBitmap(60, 60, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        assertEquals(listOf("q"), drawn)
    }
}
