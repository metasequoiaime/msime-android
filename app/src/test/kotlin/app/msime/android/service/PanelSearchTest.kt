/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.EditText
import android.widget.TextView
import app.msime.android.R
import app.msime.android.data.GlyphFilter
import app.msime.android.data.RecentItems
import app.msime.android.ime.Surface
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.panels.PanelTab
import app.msime.android.settings.SettingKeys
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class PanelSearchTest {
    @Before
    fun drawEveryGlyph() {
        GlyphFilter.glyphs = { true }
    }

    @After
    fun askTheDeviceAgain() {
        GlyphFilter.glyphs = GlyphFilter.deviceGlyphs
    }

    private fun ServiceHarness.search() = unified.search!!

    private fun ServiceHarness.tap(action: KeyAction, gesture: Int = KeyboardLayouts.ACTION_TAP) =
        search().onKey(KeyboardLayouts.Key("", action), gesture)

    private fun ServiceHarness.spell(word: String) = word.forEach { tap(KeyAction.Letter(it)) }

    private fun ServiceHarness.open(tab: PanelTab): ServiceHarness {
        press(KeyAction.Symbols)
        unified.show(tab)
        unified.onSearch()
        return this
    }

    private fun ServiceHarness.shown() = search().page.items.map { it.text }

    private fun texts(root: View): List<TextView> = when {
        root.visibility != View.VISIBLE -> emptyList()
        root is TextView -> listOf(root)
        root is ViewGroup -> (0 until root.childCount).flatMap { texts(root.getChildAt(it)) }
        else -> emptyList()
    }

    private fun ServiceHarness.press(label: String) = generateSequence(
        texts(search().view).first { it.text.toString() == label } as View?
    ) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()

    private fun ServiceHarness.searching() = service.panelHost.surface == Surface.Custom(search())

    @Test
    fun theSearchOpensOverTheKeyboardWithWordsToTap() {
        val harness = ServiceHarness().open(PanelTab.SYMBOL)

        val words = texts(harness.search().view).flatMap { listOf("${it.text}", "${it.hint}") }
        assertTrue(words.toString(), "拼音、名称，或照样子打 1/2" in words)
        assertTrue(words.toString(), "箭头" in words)
        harness.press("箭头")

        assertEquals("箭头", harness.search().typed)
        assertEquals("→" to "右箭头", harness.search().page.items.first().let { it.text to it.name })
    }

    @Test
    fun theFieldStandsOnTopOfTheKeyboardInsteadOfCoveringIt() {
        val harness = ServiceHarness()
        harness.press(KeyAction.Symbols)
        val panel = harness.unified.view.parent as View
        val before = panel.layoutParams.height
        harness.unified.onSearch()

        assertTrue(panel.layoutParams.height > before)
    }

    @Test
    fun whatWasUsedLastComesFirstWithItsName() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("fengye")
        harness.tap(KeyAction.Space)
        harness.tap(KeyAction.Shift)
        harness.search().onClear()

        assertEquals("🍁" to "枫叶", harness.search().page.items.first().let { it.text to it.name })
        harness.search().onNextScope()
        assertFalse("🍁" in harness.shown())
    }

    @Test
    fun theSpaceBarSaysWhatItPicksEvenWithoutASchemeName() {
        settingsPreferences().edit().putBoolean(SettingKeys.AndroidSpaceLabel.STORAGE, false).commit()
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        val keys = generateSequence(listOf(harness.search().view)) { level ->
            level.filterIsInstance<ViewGroup>()
                .flatMap { group -> (0 until group.childCount).map(group::getChildAt) }
                .takeIf { it.isNotEmpty() }
        }.flatten().filterIsInstance<KeyboardView>().single()
        keys.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        keys.layout(0, 0, keys.measuredWidth, keys.measuredHeight)
        val drawn = mutableListOf<String>()
        keys.draw(object : Canvas(Bitmap.createBitmap(411, keys.measuredHeight, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })

        assertTrue("$drawn", application.getString(R.string.panel_search_first) in drawn)
    }

    @Test
    fun slidingAlongTheSpaceBarTypesNothing() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("fengye")
        harness.tap(KeyAction.Space, KeyboardLayouts.ACTION_SWIPE_LEFT)
        harness.tap(KeyAction.Space, KeyboardLayouts.ACTION_SWIPE_RIGHT)
        assertEquals(emptyList<String>(), harness.committed)

        harness.tap(KeyAction.Space)
        assertEquals(listOf("🍁"), harness.committed)
    }

    @Test
    fun theEllipsisIsFoundByItsUsualSpelling() {
        val harness = ServiceHarness().open(PanelTab.SYMBOL)
        for (spelling in listOf("shenglue", "shenglve")) {
            harness.search().onClear()
            harness.spell(spelling)
            assertTrue(spelling, "…" in harness.shown())
        }
    }

    @Test
    fun symbolsAreFoundByDrawingThem() {
        val harness = ServiceHarness().open(PanelTab.SYMBOL)
        harness.tap(KeyAction.NumberPage)
        harness.tap(KeyAction.Literal("1"))
        harness.tap(KeyAction.Literal("/"))
        harness.tap(KeyAction.Literal("2"))
        assertEquals("½", harness.shown().first())
        assertTrue("⅓" in harness.search().page.akin.map { it.text })

        harness.search().onClear()
        harness.tap(KeyAction.Punctuation('-'))
        harness.tap(KeyAction.Literal(">"))
        harness.tap(KeyAction.Enter)
        assertEquals(listOf("→"), harness.committed)
    }

    @Test
    fun aWordFindsOnlyItsOwnKindAndTheScopeKeyMovesOn() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("xiaolian")
        assertEquals("😀", harness.shown().first())

        harness.open(PanelTab.SYMBOL).spell("jiantou")
        assertTrue("→" in harness.shown())
        assertFalse("😀" in harness.shown())

        harness.press("符号")
        assertEquals(PanelTab.EMOJI, harness.search().tab)
        assertEquals("jiantou", harness.search().typed)
    }

    @Test
    fun aKindWithoutTheWordPointsAtTheOneThatHasIt() {
        val harness = ServiceHarness().open(PanelTab.KAOMOJI)
        harness.spell("fengye")
        assertEquals("颜文字里没有", harness.search().page.message)
        val elsewhere = harness.search().page.shortcuts.single()
        assertTrue(elsewhere.label, elsewhere.label.startsWith("表情里有 🍁"))
        harness.press(elsewhere.label)

        assertEquals(PanelTab.EMOJI, harness.search().tab)
        assertEquals("🍁", harness.shown().first())
    }

    @Test
    fun oneAfterAnotherGoesInAndTheSearchStays() {
        for (tab in listOf(PanelTab.EMOJI to "xiao", PanelTab.SYMBOL to "jiantou")) {
            val harness = ServiceHarness().open(tab.first)
            harness.spell(tab.second)
            harness.tap(KeyAction.Space)
            harness.press(harness.shown()[1])

            assertEquals(harness.shown().take(2), harness.committed)
            assertTrue(harness.searching())
        }
    }

    @Test
    fun aLockedSymbolPageIsStillLockedAfterTheSearch() {
        val harness = ServiceHarness()
        harness.press(KeyAction.Symbols)
        harness.unified.onToggleLock()
        harness.unified.onSearch()
        harness.search().onBack()
        harness.unified.onItemTap(0, "→")

        assertEquals(Surface.Custom(harness.unified), harness.service.panelHost.surface)
    }

    @Test
    fun deleteTakesOneLetterThenGoesBackToThePanel() {
        val harness = ServiceHarness().open(PanelTab.KAOMOJI)
        harness.spell("ku")
        harness.tap(KeyAction.Delete)
        assertEquals("k", harness.search().typed)
        harness.tap(KeyAction.Delete)
        assertEquals("", harness.search().typed)
        assertEquals(emptyList<String>(), harness.edits)

        harness.tap(KeyAction.Delete)
        assertEquals(Surface.Custom(harness.unified), harness.service.panelHost.surface)
        assertEquals("颜文字", texts(harness.unified.view).first { it.isSelected }.text.toString())
    }

    private fun ServiceHarness.field() = texts(search().view).filterIsInstance<EditText>().single()

    private fun ServiceHarness.touchTheStartOfTheField() {
        val field = field()
        field.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY)
        )
        field.layout(0, 0, 400, 40)
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val touch = MotionEvent.obtain(0, 0, action, 0f, 20f, 0)
            field.dispatchTouchEvent(touch)
            touch.recycle()
        }
    }

    @Test
    fun theFieldShowsACursorAfterWhatWasTyped() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        assertTrue(harness.field().isFocused && harness.field().isCursorVisible)
        assertFalse(harness.field().showSoftInputOnFocus)

        harness.spell("ku")

        assertEquals("ku", harness.field().text.toString())
        assertEquals(2, harness.field().selectionStart)
    }

    @Test
    fun touchingTheFieldMovesTheCursorAndKeysWorkThere() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("ku")
        harness.touchTheStartOfTheField()
        assertEquals(0, harness.field().selectionStart)

        harness.spell("s")
        assertEquals("sku", harness.search().typed)
        assertEquals(1, harness.field().selectionStart)
        harness.search().onNextScope()
        assertEquals(1, harness.field().selectionStart)

        harness.tap(KeyAction.Delete)
        harness.tap(KeyAction.Delete)
        assertEquals("ku", harness.search().typed)
        assertTrue(harness.searching())
        assertFalse(harness.search().onRepeat(KeyboardLayouts.Key("", KeyAction.Delete)))
    }

    @Test
    fun aScreenReaderMovesTheCursorAndFillsTheField() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("ku")
        val start = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, 0)
        }
        harness.field().setSelection(0)
        harness.field().performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, start)
        harness.spell("s")
        assertEquals("sku", harness.search().typed)

        val words = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "FengYe")
        }
        harness.field().performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_TEXT, words)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("fengye", harness.search().typed)
        assertEquals("🍁", harness.shown().first())
    }

    @Test
    fun aScreenReaderCutsWhatWasTyped() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("ku")
        val all = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, 2)
        }
        harness.field().performAccessibilityAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, all)
        harness.field().performAccessibilityAction(AccessibilityNodeInfo.ACTION_CUT, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", harness.field().text.toString())

        harness.spell("s")
        assertEquals("s", harness.search().typed)
    }

    @Test
    fun theArrowsOfAHardwareKeyboardMoveTheCursor() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("ku")
        fun down(code: Int) = assertTrue(harness.search().key(KeyEvent(KeyEvent.ACTION_DOWN, code)))
        repeat(3) { down(KeyEvent.KEYCODE_DPAD_LEFT) }
        down(KeyEvent.KEYCODE_DPAD_RIGHT)
        harness.spell("s")
        assertEquals("ksu", harness.search().typed)
        down(KeyEvent.KEYCODE_MOVE_HOME)
        harness.spell("a")
        down(KeyEvent.KEYCODE_MOVE_END)
        harness.spell("z")
        assertEquals("aksuz", harness.search().typed)
    }

    @Test
    fun aHeldDeleteStopsBeforeLeavingTheSearch() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("ku")
        val delete = KeyboardLayouts.Key("", KeyAction.Delete)

        assertTrue(harness.search().onRepeat(delete))
        assertFalse(harness.search().onRepeat(delete))
        assertFalse(harness.search().onRepeat(delete))
        assertTrue(harness.searching())
    }

    @Test
    fun nothingFoundIsSaidAndPicksNothing() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        harness.spell("qqqqq")
        harness.tap(KeyAction.Space)

        assertEquals(emptyList<String>(), harness.shown())
        assertTrue(texts(harness.search().view).any { it.text.toString() == "没有找到，换个说法试试" })
        assertEquals(emptyList<String>(), harness.committed)
    }

    @Test
    fun aHardwareKeyboardTypesIntoTheSearchAndItsHeldDeleteStaysThere() {
        val harness = ServiceHarness().open(PanelTab.EMOJI)
        fun down(code: Int, repeat: Int = 0) = harness.search().key(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, repeat))
        for (code in listOf(KeyEvent.KEYCODE_K, KeyEvent.KEYCODE_U)) assertTrue(down(code))
        assertEquals("ku", harness.search().typed)
        for (repeat in 0..5) assertTrue(down(KeyEvent.KEYCODE_DEL, repeat))
        assertEquals("", harness.search().typed)
        assertTrue(harness.searching())
        assertEquals(emptyList<String>(), harness.edits)

        assertTrue(down(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(Surface.Custom(harness.unified), harness.service.panelHost.surface)
    }

    @Test
    fun aPasswordFieldRemembersNothingFound() {
        val harness = ServiceHarness(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        harness.open(PanelTab.EMOJI).spell("xiaolian")
        harness.tap(KeyAction.Space)

        assertEquals(listOf("😀"), harness.committed)
        assertEquals(emptyList<String>(), RecentItems(application).list())
    }

    @Test
    fun recentItemsOfferNoSearch() {
        val harness = ServiceHarness()
        harness.press(KeyAction.Symbols)
        assertTrue(texts(harness.unified.view).any { it.text.toString() == "搜索" })
        harness.unified.show(PanelTab.RECENT)
        assertFalse(texts(harness.unified.view).any { it.text.toString() == "搜索" })
    }
}
