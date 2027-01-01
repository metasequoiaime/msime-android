/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.content.Intent
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.R
import app.msime.android.panels.ToolDrawable
import app.msime.android.panels.ToolIcon
import app.msime.android.panels.ToolbarView
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class ToolbarSettingsActivityTest {
    private fun View.all(): List<View> = listOf(this) +
        (this as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { g.getChildAt(it).all() } }.orEmpty()

    @Test
    fun bothPagesAreListedAsSettingsEntries() {
        val app = RuntimeEnvironment.getApplication()
        val entries = app.packageManager
            .queryIntentActivities(Intent("app.msime.android.action.SETTINGS_ENTRY").setPackage(app.packageName), 0)
            .map { it.activityInfo.name.substringAfterLast('.') }
        assertTrue(entries.containsAll(listOf("SwipeSymbolsActivity", "ToolbarSettingsActivity")))
    }

    @Test
    fun editsOnTheToolbarPageAreStored() {
        val screen = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup().get()
        screen.window.decorView.all().first { it.contentDescription == "单手模式" }.performClick()
        assertEquals(
            listOf("settings", "translate", "skin", "clipboard", "one_handed"),
            ToolbarSettings(SettingsStore(screen)).toolbarItems()
        )
    }

    private fun ToolbarSettingsActivity.shown(description: String): View =
        window.decorView.all().first { it.contentDescription == description }

    private fun ToolbarSettingsActivity.stored() = ToolbarSettings(SettingsStore(this)).toolbarItems()

    @Test
    fun theToolbarPageShowsTheCurrentStatesAndFollowsThemOnReturn() {
        ToolbarSettings(SettingsStore(RuntimeEnvironment.getApplication())).setToolbarItems(listOf("trad"))
        val controller = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup()
        val screen = controller.get()
        fun scripts() = screen.window.decorView.all()
            .mapNotNull { ((it as? ImageView)?.drawable as? ToolDrawable)?.icon }
            .filterIsInstance<ToolIcon.Glyph>()
            .map { screen.getString(it.text) }
        assertEquals(listOf("简", "简"), scripts())
        controller.pause()
        SettingsStore(screen).setBool(SettingKeys.InputCharacterSet.STORAGE, true)
        controller.resume()
        assertEquals(listOf("繁", "繁"), scripts())
    }

    @Test
    fun anArrangementMadeElsewhereIsShownOnReturnAndSurvivesTheNextEdit() {
        val controller = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup()
        val screen = controller.get()
        controller.pause()
        ToolbarSettings(SettingsStore(screen)).setToolbarItems(listOf("trad", "symbols"))
        controller.resume()

        screen.shown("移除简繁").performClick()

        assertEquals(listOf("symbols"), screen.stored())
    }

    @Test
    fun aToolIsRemovedWithItsCrossAndTheFactoryRowComesBackWithRestore() {
        val screen = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup().get()
        val restore = screen.window.decorView.all().filterIsInstance<TextView>().first { "${it.text}" == "恢复默认" }
        assertEquals(View.GONE, restore.visibility)

        screen.shown("移除翻译").performClick()

        assertEquals(listOf("settings", "skin", "clipboard"), screen.stored())
        assertEquals(View.VISIBLE, restore.visibility)
        restore.performClick()
        assertEquals(SettingKeys.AndroidToolbarItems.DEFAULT, screen.stored())
    }

    private fun ToolbarSettingsActivity.touch(action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        window.decorView.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun ToolbarSettingsActivity.grab(): Triple<Float, Float, Int> {
        val row = shown("工具栏上的设置") as ViewGroup
        val at = IntArray(2)
        row.getChildAt(0).getLocationInWindow(at)
        val x = at[0] + row.getChildAt(0).width / 2f
        val y = at[1] + row.height / 2f
        touch(MotionEvent.ACTION_DOWN, x, y)
        return Triple(x, y, row.height)
    }

    private fun ToolbarSettingsActivity.rows(): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        val list = shown("工具栏上的设置").parent as ViewGroup
        return (0 until list.childCount).map { "${list.getChildAt(it).contentDescription}".removePrefix("工具栏上的") }
    }

    private fun opened() = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup().visible()

    @Test
    fun draggingTheHandleMovesATool() {
        val screen = opened().get()
        val (x, y, height) = screen.grab()
        screen.touch(MotionEvent.ACTION_MOVE, x, y + height * 2f)
        assertEquals(SettingKeys.AndroidToolbarItems.DEFAULT, screen.stored())
        screen.touch(MotionEvent.ACTION_UP, x, y + height * 2f)

        assertEquals(listOf("translate", "skin", "settings", "clipboard"), screen.stored())
        assertEquals(listOf("翻译", "皮肤", "设置", "剪贴板"), screen.rows())
    }

    @Test
    fun aDragTheSystemTakesAwayChangesNothing() {
        val screen = opened().get()
        val (x, y, height) = screen.grab()
        screen.touch(MotionEvent.ACTION_MOVE, x, y + height)
        screen.touch(MotionEvent.ACTION_CANCEL, x, y + height)

        assertEquals(SettingKeys.AndroidToolbarItems.DEFAULT, screen.stored())
        assertEquals(listOf("设置", "翻译", "皮肤", "剪贴板"), screen.rows())
        assertEquals(0f, screen.shown("工具栏上的设置").translationY)
    }

    @Test
    fun comingBackDuringADragLeavesTheRowsUnderTheFinger() {
        val controller = opened()
        val screen = controller.get()
        val (x, y, height) = screen.grab()
        screen.touch(MotionEvent.ACTION_MOVE, x, y + height)
        SettingsStore(screen).setBool(SettingKeys.InputCharacterSet.STORAGE, true)
        controller.pause().resume()
        screen.touch(MotionEvent.ACTION_UP, x, y + height)

        assertEquals(listOf("翻译", "设置", "皮肤", "剪贴板"), screen.rows())
    }

    @Test
    fun aScreenReaderCanMoveAToolWithoutDragging() {
        val screen = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup().get()

        assertTrue(screen.shown("工具栏上的设置").performAccessibilityAction(R.id.toolbar_move_right, null))
        assertEquals(listOf("translate", "settings", "skin", "clipboard"), screen.stored())

        assertTrue(screen.shown("工具栏上的设置").performAccessibilityAction(R.id.toolbar_move_left, null))
        assertEquals(SettingKeys.AndroidToolbarItems.DEFAULT, screen.stored())
    }

    private fun free(mic: String = "toolbar") {
        val store = SettingsStore(RuntimeEnvironment.getApplication())
        store.setString(SettingKeys.AndroidToolbarLayout.STORAGE, "free")
        store.setString(SettingKeys.AndroidVoiceKey.STORAGE, mic)
        ToolbarSettings(store).setToolbarItems(listOf("menu", "clipboard", "mic", "hide"))
    }

    private fun ToolbarSettingsActivity.previewed(): List<String> {
        shadowOf(Looper.getMainLooper()).idle()
        val bar = window.decorView.all().filterIsInstance<ToolbarView>().single()
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(52, View.MeasureSpec.EXACTLY)
        )
        bar.layout(0, 0, 360, 52)
        return (0 until bar.childCount).map(bar::getChildAt).sortedBy { it.left }
            .map { "${it.contentDescription}" }
    }

    @Test
    fun theThreeHaveRowsThatMoveAndCannotBeRemoved() {
        free()
        val screen = opened().get()

        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.previewed())
        val described = screen.window.decorView.all().map { "${it.contentDescription}" }
        assertTrue("移除剪贴板" in described)
        for (name in listOf("功能菜单", "语音输入", "收起键盘")) {
            assertTrue("工具栏上的$name" in described)
            assertTrue("移除$name" !in described)
        }
        for (name in listOf("功能菜单", "语音输入", "收起键盘")) {
            screen.shown("工具栏上的$name").performAccessibilityAction(R.id.toolbar_move_left, null)
        }
        assertEquals(listOf("menu", "mic", "hide", "clipboard"), screen.stored())
    }

    @Test
    fun draggingTheHandleOfTheHideButtonMovesIt() {
        free()
        val screen = opened().get()
        val row = screen.shown("工具栏上的收起键盘") as ViewGroup
        val at = IntArray(2)
        row.getChildAt(0).getLocationInWindow(at)
        val x = at[0] + row.getChildAt(0).width / 2f
        val y = at[1] + row.height / 2f

        screen.touch(MotionEvent.ACTION_DOWN, x, y)
        screen.touch(MotionEvent.ACTION_MOVE, x, y - row.height * 3f)
        screen.touch(MotionEvent.ACTION_UP, x, y - row.height * 3f)

        assertEquals(listOf("hide", "menu", "clipboard", "mic"), screen.stored())
        assertEquals(listOf("收起键盘", "功能菜单", "剪贴板", "语音输入"), screen.previewed())
    }

    @Test
    fun aMicrophoneOnTheSpaceBarHasNoRowAndRestoreGivesTheFreeDefault() {
        free("space")
        val screen = opened().get()
        assertEquals(listOf("功能菜单", "剪贴板", "收起键盘"), screen.previewed())
        assertTrue(screen.window.decorView.all().none { it.contentDescription == "工具栏上的语音输入" })

        screen.window.decorView.all().filterIsInstance<TextView>().first { "${it.text}" == "恢复默认" }.performClick()

        assertEquals(listOf("menu", "clipboard", "emoji", "phrases", "trad", "mic", "hide"), screen.stored())
    }

    @Test
    fun anEditOnThePageAfterSwitchingLayoutsKeepsEveryStoredItem() {
        free()
        SettingsStore(RuntimeEnvironment.getApplication())
            .setString(SettingKeys.AndroidToolbarLayout.STORAGE, "fixed")
        ToolbarSettings(SettingsStore(RuntimeEnvironment.getApplication()))
            .setToolbarItems(listOf("menu", "clipboard", "emoji", "trad", "mic", "hide"))
        val screen = opened().get()

        screen.shown("移除简繁").performClick()

        assertEquals(listOf("menu", "clipboard", "emoji", "mic", "hide"), screen.stored())
    }

    private fun ToolbarSettingsActivity.pick(setting: String, option: Int) {
        val holder = window.decorView.all().single { it.tag == setting }
        holder.all().first { it.hasOnClickListeners() }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val list = (ShadowDialog.getLatestDialog() as AlertDialog).listView as AdapterView<*>
        list.performItemClick(list, option, option.toLong())
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun ToolbarSettingsActivity.listed(): List<String> = window.decorView.all()
        .map { "${it.contentDescription}" }
        .filter { it.startsWith("工具栏上的") }
        .map { it.removePrefix("工具栏上的") }

    @Test
    fun switchingTheToolbarLayoutOnThePageRedrawsTheListAndThePreview() {
        free()
        val screen = opened().get()
        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.listed())

        screen.pick(SettingKeys.AndroidToolbarLayout.KEY, 0)

        assertEquals(listOf("剪贴板"), screen.listed())
        assertEquals(listOf("表情", "剪贴板", "功能菜单", "语音输入", "收起键盘"), screen.previewed())

        screen.pick(SettingKeys.AndroidToolbarLayout.KEY, 1)

        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.listed())
        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.previewed())
    }

    @Test
    fun movingTheMicrophoneOnThePageRedrawsTheListAndThePreview() {
        free()
        val screen = opened().get()

        screen.pick(SettingKeys.AndroidVoiceKey.KEY, 0)

        assertEquals(listOf("功能菜单", "剪贴板", "收起键盘"), screen.listed())
        assertEquals(listOf("功能菜单", "剪贴板", "收起键盘"), screen.previewed())

        screen.pick(SettingKeys.AndroidVoiceKey.KEY, 1)

        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.listed())
        assertEquals(listOf("功能菜单", "剪贴板", "语音输入", "收起键盘"), screen.previewed())
    }

    @Test
    fun theToolbarPageTakesSixToolsBesideEmojiAndTheThreeButtons() {
        free()
        val store = ToolbarSettings(SettingsStore(RuntimeEnvironment.getApplication()))
        store.setToolbarItems(listOf("menu", "clipboard", "phrases", "trad", "mic", "hide"))
        val screen = opened().get()

        for (name in listOf("表情", "设置", "翻译", "皮肤")) screen.shown(name).performClick()
        val full = listOf(
            "menu", "clipboard", "phrases", "trad", "emoji", "settings", "translate", "skin", "mic", "hide"
        )
        assertEquals(full, screen.stored())

        screen.shown("符号").performClick()

        assertEquals(full, screen.stored())
        assertEquals("工具栏已满", ShadowToast.getTextOfLatestToast())
    }
}
