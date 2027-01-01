/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import app.msime.android.R
import app.msime.android.panels.PopupLayer
import java.time.Duration
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import org.robolectric.util.ReflectionHelpers

private const val FRAME_MILLIS = 10L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class KeyPreviewFadeTest {
    private val screen = Robolectric.buildActivity(Activity::class.java).also { it.get().setTheme(R.style.Theme_Msime) }
    private lateinit var layer: PopupLayer
    private lateinit var popup: KeyPopup
    private lateinit var keyboard: KeyboardView
    private val key = RectF(100f, 200f, 135f, 245f)

    @Before
    fun open() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(FRAME_MILLIS))
        screen.create()
        layer = PopupLayer(screen.get())
        keyboard = KeyboardView(screen.get()).apply { setLayout(KeyboardLayout.QWERTY) }
        val stage = FrameLayout(screen.get())
        stage.addView(keyboard, FrameLayout.LayoutParams(411, FrameLayout.LayoutParams.WRAP_CONTENT))
        stage.addView(layer)
        screen.get().setContentView(stage)
        screen.start().resume().visible()
        popup = KeyPopup(layer)
        keyboard.setKeyPopup(popup)
    }

    @After
    fun restoreAnimations() = animatorScale(1f)

    private fun animatorScale(scale: Float) {
        ReflectionHelpers.callStaticMethod<Any?>(
            ValueAnimator::class.java,
            "setDurationScale",
            ReflectionHelpers.ClassParameter.from(Float::class.javaPrimitiveType, scale)
        )
    }

    private fun pass(millis: Long) = repeat((millis / FRAME_MILLIS).toInt()) {
        ShadowLooper.idleMainLooper(FRAME_MILLIS, TimeUnit.MILLISECONDS)
    }

    private val bubble: View get() = layer.getChildAt(layer.childCount - 1)

    @Test
    fun aQuickTapIsShownLongEnoughAndThenFades() {
        popup.showPreview(key, "q")
        pass(30)
        popup.releasePreview()
        pass(80)
        assertTrue(popup.isPreviewShowing)
        assertEquals(1f, bubble.alpha)

        pass(50)
        assertTrue("${bubble.alpha}", bubble.alpha > 0f && bubble.alpha < 1f)
        pass(80)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun aLongPressStartsFadingAsSoonAsItIsReleased() {
        popup.showPreview(key, "q")
        pass(200)
        popup.releasePreview()
        pass(40)
        assertTrue("${bubble.alpha}", bubble.alpha < 1f)
        pass(70)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun theNextKeyTakesTheBubbleAtFullStrengthAndKeepsIt() {
        popup.showPreview(key, "q")
        pass(200)
        popup.releasePreview()
        pass(40)
        popup.showPreview(key, "w")
        assertEquals(1f, bubble.alpha)
        pass(300)
        assertTrue(popup.isPreviewShowing)
        assertEquals(1f, bubble.alpha)
        popup.releasePreview()
        pass(120)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun theNextKeyBeforeTheFadeBeginsKeepsItsBubbleToo() {
        popup.showPreview(key, "q")
        popup.releasePreview()
        pass(50)
        popup.showPreview(key, "w")
        pass(300)
        assertTrue(popup.isPreviewShowing)
        assertEquals(1f, bubble.alpha)
    }

    @Test
    fun withSystemAnimationsOffTheBubbleGoesWithoutFading() {
        animatorScale(0f)
        popup.showPreview(key, "q")
        popup.releasePreview()
        pass(100)
        assertTrue(popup.isPreviewShowing)
        pass(50)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun aDismissedBubbleGoesAtOnce() {
        popup.showPreview(key, "q")
        popup.releasePreview()
        popup.dismissPreview()
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun theBubbleStandsOffTheKeysWithARoundedShadow() {
        popup.showPreview(key, "q")
        pass(20)
        val edge = Outline()
        bubble.outlineProvider.getOutline(bubble, edge)
        val box = Rect()
        assertTrue(bubble.elevation > 0f)
        assertTrue(edge.getRect(box))
        assertEquals(Rect(0, 0, bubble.width, bubble.height), box)
        assertTrue(edge.radius > 0f)
    }

    private fun touchMiddleLetter(action: Int) {
        val at = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(at, at, action, keyboard.width / 2f, keyboard.height * 0.4f, 0)
        keyboard.onTouchEvent(event)
        event.recycle()
    }

    @Test
    fun alternatesReplaceTheBubbleAtOnce() {
        touchMiddleLetter(MotionEvent.ACTION_DOWN)
        assertTrue(popup.isPreviewShowing)
        pass(600)
        assertTrue(popup.isAltShowing)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun aCancelledTouchTakesTheBubbleAtOnce() {
        touchMiddleLetter(MotionEvent.ACTION_DOWN)
        assertTrue(popup.isPreviewShowing)
        touchMiddleLetter(MotionEvent.ACTION_CANCEL)
        assertFalse(popup.isPreviewShowing)
    }

    @Test
    fun anOpeningMenuIsNotCoveredByTheBubble() {
        popup.showPreview(key, "q")
        popup.showMenu(keyboard, listOf(KeyPopup.MenuItem("表情") {}))
        assertFalse(popup.isPreviewShowing)
    }
}
