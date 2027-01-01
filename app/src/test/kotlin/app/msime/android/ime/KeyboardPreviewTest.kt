/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import app.msime.android.R
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.LiftSpace
import app.msime.android.keyboard.PreeditChip
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingPage
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ui.SettingsPreview
import com.google.android.material.card.MaterialCardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class KeyboardPreviewTest {
    private val application = RuntimeEnvironment.getApplication()
    private val stored = SettingsStore(application).raw()
    private lateinit var screen: SettingsActivity

    private fun open(page: SettingPage = SettingPage.APPEARANCE) {
        val intent = Intent(application, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().visible().get()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun preview(): ViewGroup = screen.findViewById(R.id.settings_preview)

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private inline fun <reified T : View> inPreview() =
        descendants(preview()).filterIsInstance<T>().single { it.id != R.id.next_words }

    private fun settle(width: Int = 1080, height: Int = 2000) {
        idle()
        val root = screen.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)
    }

    private class Recording(private val drawn: MutableList<String>) :
        Canvas(Bitmap.createBitmap(1080, 2000, Bitmap.Config.ARGB_8888)) {
        override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
            drawn.add("round $rect $rx ${paint.color} ${paint.style}")
        }

        override fun drawRoundRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            rx: Float,
            ry: Float,
            paint: Paint
        ) {
            drawn.add("round $left $top $right $bottom $rx ${paint.color}")
        }

        override fun drawRect(rect: RectF, paint: Paint) {
            drawn.add("rect $rect ${paint.color} ${paint.style}")
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            drawn.add("rect $left $top $right $bottom ${paint.color}")
        }

        override fun drawPath(path: Path, paint: Paint) {
            drawn.add("path ${paint.color} ${paint.style}")
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            drawn.add("text $text $x $y ${paint.textSize} ${paint.color}")
        }
    }

    private fun picture(): List<String> {
        settle()
        val drawn = mutableListOf("box ${preview().width} ${preview().height}")
        val canvas = Recording(drawn)
        for (view in listOf(inPreview<PreeditChip>(), inPreview<CandidateView>(), inPreview<KeyboardView>())) {
            drawn.add("view ${view.width} ${view.height}")
            view.draw(canvas)
        }
        return drawn
    }

    private fun show(pending: Map<String, Int>) = (preview() as SettingsPreview).show(pending)

    @Test
    fun theAppearancePageShowsARealKeyboardAboveTheScrollingSettings() {
        open()
        settle()
        assertEquals(View.VISIBLE, preview().visibility)
        assertTrue(preview().height > 0)
        assertFalse(generateSequence(preview().parent) { it.parent }.any { it is ScrollView })
        assertTrue(inPreview<KeyboardView>().isShown)
        assertEquals("shui'shan", inPreview<PreeditChip>().getText())
        assertTrue(inPreview<CandidateView>().candidates.size > 1)
    }

    @Test
    @Config(qualifiers = "+night")
    fun theDarkPreviewFollowsTheSystemWhateverThePagesUse() {
        stored.edit().putString("appearance.theme_settings", "light").commit()
        open()
        val followed = picture()
        stored.edit().putString("appearance.theme_mode", "dark").commit()
        show(emptyMap())
        assertEquals(picture(), followed)
        stored.edit().putString("appearance.theme_mode", "light").commit()
        show(emptyMap())
        assertNotEquals(followed, picture())
    }

    @Test
    fun otherPagesHaveNoPreview() {
        open(SettingPage.KEYBOARD)
        assertEquals(View.GONE, preview().visibility)
        assertNull(descendants(preview()).filterIsInstance<KeyboardView>().firstOrNull())
    }

    @Test
    fun everySliderChangesThePictureWhileHeldWithoutBeingWritten() {
        open()
        val changes = mapOf(
            "android.key_radius" to 20,
            "key_h_margin" to 6,
            "key_v_margin" to 6,
            "appearance.font_size" to 28,
            "android.candidate_bar_height" to 160,
            "keyboard_height_percent" to 45
        )
        for ((key, value) in changes) {
            show(emptyMap())
            val before = picture()
            show(emptyMap())
            assertEquals(key, before, picture())
            show(mapOf(key to value))
            assertNotEquals(key, before, picture())
            assertFalse(key, stored.contains(key))
        }
    }

    @Test
    fun theBottomLiftRaisesThePictureWhileHeld() {
        open()
        fun drawnHeight(): Int {
            settle()
            return preview().getChildAt(0).height
        }
        show(emptyMap())
        val before = drawnHeight()
        show(mapOf("android.keyboard_bottom_lift" to 60))
        val raised = drawnHeight() - before
        assertEquals(60 * screen.resources.displayMetrics.density, raised.toFloat(), 1f)
        assertFalse(stored.contains("android.keyboard_bottom_lift"))
    }

    @Test
    fun everyOtherAppearanceChangeShowsOnceStored() {
        open()
        val changes = listOf<SharedPreferences.Editor.() -> Unit>(
            { putString("keyboard_theme", "nord_dark") },
            { putBoolean("key_border_stroke", true) },
            { putBoolean("android.key_border", false) },
            { putString("appearance.cand_text_color", "#FF0000") }
        )
        for (change in changes) {
            show(emptyMap())
            val before = picture()
            show(emptyMap())
            assertEquals(before, picture())
            stored.edit().apply(change).commit()
            show(emptyMap())
            assertNotEquals(before, picture())
        }
    }

    @Test
    fun itLeavesRoomForTheSlidersAndShrinksToFit() {
        open()
        for (height in listOf(2000, 1400, 1000)) {
            settle(height = height)
            val room = (preview().parent as View).height
            assertTrue("$height", preview().height <= room * 0.65f)
            assertTrue("$height", preview().height > 0)
        }
    }

    @Test
    fun itFoldsAwayWhenThereIsAlmostNoRoom() {
        open()
        settle(height = 500)
        assertEquals(0, preview().height)
    }

    @Test
    fun whileASliderIsHeldTheScreenBelowDoesNotMove() {
        open()
        settle()
        val held = preview().height
        show(mapOf("keyboard_height_percent" to 25))
        settle()
        assertEquals(held, preview().height)
    }

    private fun dp(value: Float) = value * screen.resources.displayMetrics.density

    private fun screenHeight() = screen.resources.displayMetrics.heightPixels

    private fun keyboardBounds(): RectF {
        val root = preview().getChildAt(0)
        val left = root.translationX
        val top = root.translationY
        return RectF(left, top, left + root.width * root.scaleX, top + root.height * root.scaleY)
    }

    private fun assertKeyboardInsideCard() {
        val keyboard = keyboardBounds()
        assertTrue("$keyboard", keyboard.left >= dp(8f) - 1)
        assertTrue("$keyboard", keyboard.right <= preview().width - dp(8f) + 1)
        assertTrue("$keyboard", keyboard.top >= dp(8f) - 1)
        assertTrue("$keyboard", keyboard.bottom <= preview().height - dp(8f) + 1)
        assertEquals("$keyboard", keyboard.left, preview().width - keyboard.right, 1.5f)
        assertEquals("$keyboard", keyboard.top, preview().height - keyboard.bottom, 1.5f)
    }

    private fun settleScreen() = settle(screen.resources.displayMetrics.widthPixels, screenHeight())

    @Test
    fun itIsACardLinedUpWithTheSettingsCardsBelow() {
        open()
        settleScreen()
        val content = screen.findViewById<ViewGroup>(R.id.settings_content)
        val card = descendants(content).filterIsInstance<MaterialCardView>().first()
        val scroll = content.parent as ScrollView
        assertNotNull(preview().background)
        assertEquals(scroll.left + content.left + card.left, preview().left)
        assertEquals(card.width, preview().width)
        val toolbar = screen.findViewById<View>(R.id.toolbar)
        val previewAt = IntArray(2).also { preview().getLocationInWindow(it) }
        val toolbarAt = IntArray(2).also { toolbar.getLocationInWindow(it) }
        val gap = previewAt[1] - (toolbarAt[1] + toolbar.height)
        assertTrue("$gap", gap >= 0 && gap <= dp(80f))
    }

    @Test
    fun theKeyboardSitsInTheMiddleOfTheCardAndFillsIt() {
        open()
        settleScreen()
        assertKeyboardInsideCard()
        assertTrue(preview().height <= screenHeight() / 3)
        assertTrue("${keyboardBounds()} ${preview().height}", keyboardBounds().height() >= preview().height * 0.75f)
    }

    @Test
    fun theLowestKeysStandAsFarFromTheBottomAsFromTheSides() {
        for (type in SettingsStore.KEYBOARD_26..SettingsStore.KEYBOARD_18) {
            stored.edit().clear().putInt(SettingKeys.AndroidKeyboardType.STORAGE, type).commit()
            open()
            settle()
            val keyboard = inPreview<KeyboardView>()
            val edge = keyboard.edge!!
            val below = edge.below + inPreview<LiftSpace>().height
            assertEquals("$type", edge.side, below, dp(0.6f))
        }
    }

    @Test
    fun theKeyboardKeepsItsProportionsWhenItGrows() {
        open()
        settleScreen()
        val before = keyboardBounds().let { it.height() / it.width() }
        show(mapOf("keyboard_height_percent" to 45))
        settleScreen()
        val root = preview().getChildAt(0)
        assertEquals(root.scaleX, root.scaleY, 0f)
        assertTrue(keyboardBounds().let { it.height() / it.width() } > before)
        assertKeyboardInsideCard()
    }

    @Test
    fun theSmallestAndOneHandedKeyboardsStayInsideTheCard() {
        stored.edit().putString("android.one_handed", "left").commit()
        open()
        settleScreen()
        assertKeyboardInsideCard()
        show(mapOf("keyboard_height_percent" to 25, "appearance.font_size" to 14))
        settleScreen()
        assertKeyboardInsideCard()
    }

    @Test
    fun aLargeSystemFontStaysInsideTheCard() {
        RuntimeEnvironment.setFontScale(2f)
        open()
        settleScreen()
        assertKeyboardInsideCard()
        assertTrue(preview().height <= screenHeight() / 3)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land")
    fun aSidewaysPhoneKeepsMostOfTheScreenForTheSettings() {
        open()
        settleScreen()
        assertTrue(preview().height > 0)
        assertTrue(preview().height <= screenHeight() / 3)
        assertKeyboardInsideCard()
        val scroll = screen.findViewById<View>(R.id.settings_scroll)
        assertTrue("${scroll.height}", scroll.height >= screenHeight() * 0.45f)
    }

    @Test
    @Config(qualifiers = "w320dp-h533dp")
    fun aSmallPhoneKeepsMostOfTheScreenForTheSettings() {
        open()
        settleScreen()
        assertTrue(preview().height <= screenHeight() / 3)
        val scroll = screen.findViewById<View>(R.id.settings_scroll)
        assertTrue("${scroll.height}", scroll.height >= screenHeight() * 0.45f)
    }

    @Test
    fun tappingOpensPracticeWithoutTypingOrChangingSettings() {
        open()
        settle()
        val before = stored.all.toMap()
        var reached = false
        inPreview<KeyboardView>().setOnTouchListener { _, _ ->
            reached = true
            false
        }
        val x = preview().width / 2f
        val y = preview().height * 0.8f
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            assertTrue(preview().dispatchTouchEvent(MotionEvent.obtain(0, 0, action, x, y, 0)))
        }
        idle()
        assertFalse(reached)
        assertEquals("app.msime.android.home.HomeActivity", shadowOf(screen).nextStartedActivity.component?.className)
        assertEquals(before, stored.all.toMap())
    }

    @Test
    fun aScreenReaderMeetsItAsOneButton() {
        open()
        settle()
        val info = preview().createAccessibilityNodeInfo()
        assertEquals("键盘预览，试一试", info.contentDescription.toString())
        assertEquals(Button::class.java.name, info.className.toString())
        assertEquals(
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
            preview().getChildAt(0).importantForAccessibility
        )
        assertNotNull(info)
    }

    @Test
    fun theLargePreviewTalksOnItsSpaceBarAsTheKeyboardDoes() {
        open()
        assertTrue(inPreview<KeyboardView>().talksOnSpace)

        SettingsStore(application).setBool(SettingKeys.VoiceInputVoiceInput.STORAGE, false)
        open()
        assertFalse(inPreview<KeyboardView>().talksOnSpace)
    }
}
