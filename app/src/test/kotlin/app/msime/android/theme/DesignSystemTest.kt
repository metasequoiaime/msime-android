/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.theme

import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.R
import app.msime.android.home.HomeActivity
import app.msime.android.settings.LocalizedCatalog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingPage
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ui.DesignPages
import com.google.android.material.R as MaterialR
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowDialog

private fun descendants(view: View): Sequence<View> = sequence {
    yield(view)
    if (view is ViewGroup) for (index in 0 until view.childCount) yieldAll(descendants(view.getChildAt(index)))
}

private fun Context.sp(value: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class DesignTokensTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val light: Context = ContextThemeWrapper(app, R.style.Theme_Msime)

    @Test
    fun theReferenceDimensionsAreKept() {
        assertEquals(16f, Design.PAGE_INSET_DP)
        assertEquals(56f, Design.APP_BAR_HEIGHT_DP)
        assertEquals(60f, Design.ROW_MIN_HEIGHT_DP)
        assertEquals(66f, Design.NAV_ROW_HEIGHT_DP)
        assertEquals(18f, Design.ROW_INSET_DP)
        assertEquals(22f, Design.GROUP_RADIUS_DP)
        assertEquals(5f, Design.ROW_RADIUS_DP)
        assertEquals(2f, Design.ROW_GAP_DP)
        assertEquals(40f, Design.ICON_TILE_DP)
        assertEquals(14f, Design.ICON_TILE_RADIUS_DP)
        assertEquals(28f, Design.SHEET_RADIUS_DP)
        assertEquals(54f, Design.FAB_HEIGHT_DP)
        assertEquals(46f, Design.SWITCH_WIDTH_DP)
        assertEquals(27f, Design.SWITCH_HEIGHT_DP)
    }

    @Test
    fun changingThemeInPlaceRefreshesThePageAndTextTogether() {
        assertTrue(Design.colors(light).light)
        light.theme.applyStyle(MaterialR.style.ThemeOverlay_Material3_Dark, true)
        val colors = Design.colors(light)
        assertEquals(Ui.attrColor(light, MaterialR.attr.colorSurface), colors.surface)
        assertEquals(Ui.attrColor(light, MaterialR.attr.colorOnSurface), colors.onSurface)
    }

    @Test
    fun lightPagesUseTheContainerBackgroundAndWhiteCards() {
        val colors = Design.colors(light)
        assertTrue(colors.light)
        assertEquals(Ui.attrColor(light, MaterialR.attr.colorSurfaceContainer), colors.bg)
        assertEquals(Ui.attrColor(light, MaterialR.attr.colorSurfaceContainerLowest), colors.card)
        assertEquals(0xFFEAEFEC.toInt(), app.getColor(R.color.page_bg))
        assertEquals(0xFFFFFFFF.toInt(), app.getColor(R.color.page_card))
        assertEquals(0xFF296D4F.toInt(), app.getColor(R.color.md_primary))
    }

    @Test
    fun darkPagesUseTheDimBackgroundAndHighContainerCards() {
        val dark = ContextThemeWrapper(light, R.style.Theme_Msime)
        dark.theme.applyStyle(MaterialR.style.ThemeOverlay_Material3_Dark, true)
        val colors = Design.colors(dark)
        assertFalse(colors.light)
        assertEquals(Ui.attrColor(dark, MaterialR.attr.colorSurfaceDim), colors.bg)
        assertEquals(Ui.attrColor(dark, MaterialR.attr.colorSurfaceContainerHigh), colors.card)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class DesignComponentsTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val context: Context = ContextThemeWrapper(app, R.style.Theme_Msime)

    @Test
    fun theSwitchIsFortySixByTwentySevenDp() {
        val sw = DesignSwitch(context)
        val width = Ui.dp(context, 100f)
        val height = Ui.dp(context, 100f)
        sw.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        assertEquals(Ui.dp(context, Design.SWITCH_WIDTH_DP), sw.measuredWidth)
        assertEquals(Ui.dp(context, Design.SWITCH_HEIGHT_DP), sw.measuredHeight)
    }

    @Test
    fun aScreenReaderHearsTheDesignSwitchAsASwitch() {
        assertEquals("android.widget.Switch", DesignSwitch(context).accessibilityClassName)
    }

    @Test
    fun aSectionHeaderIsThirteenSpMediumPrimary() {
        val header = Ui.sectionHeader(context, "分组")
        assertEquals(Ui.attrColor(context, MaterialR.attr.colorPrimary), header.currentTextColor)
        assertEquals(context.sp(Design.GROUP_LABEL_SP), header.textSize, 0.01f)
    }

    @Test
    fun aRowIsSixtyDpWithAnEighteenDpInsetAndTwoLines() {
        val row = Ui.row(context, 0, "标题", "说明", null, null)
        assertEquals(Ui.dp(context, Design.ROW_MIN_HEIGHT_DP), row.minimumHeight)
        assertEquals(Ui.dp(context, Design.ROW_INSET_DP), row.paddingLeft)
        assertEquals(Ui.dp(context, Design.ROW_VERTICAL_DP), row.paddingTop)
        val texts = row.getChildAt(0) as LinearLayout
        val title = texts.getChildAt(0) as TextView
        val summary = texts.getChildAt(1) as TextView
        assertEquals("标题", title.text.toString())
        assertEquals("说明", summary.text.toString())
        assertEquals(context.sp(Design.ROW_TITLE_SP), title.textSize, 0.01f)
        assertEquals(context.sp(Design.SUPPORTING_SP), summary.textSize, 0.01f)
        assertEquals(Ui.attrColor(context, MaterialR.attr.colorOnSurface), title.currentTextColor)
        assertEquals(Ui.attrColor(context, MaterialR.attr.colorOnSurfaceVariant), summary.currentTextColor)
    }

    @Test
    fun aCardIsTwentyTwoDpWithTwoDpGapsBetweenItsRows() {
        val card = Ui.card(context)
        assertEquals(Ui.dp(context, Design.GROUP_RADIUS_DP).toFloat(), card.radius, 0.01f)
        assertEquals(0, card.strokeWidth)
        assertEquals(Design.colors(context).card, card.cardBackgroundColor.defaultColor)
        val inner = card.getChildAt(0) as LinearLayout
        assertEquals(LinearLayout.SHOW_DIVIDER_MIDDLE, inner.showDividers)
        assertNotNull(inner.dividerDrawable)
    }

    @Test
    fun aNavRowIsSixtySixDpWithAFortyDpIconTile() {
        val row = Ui.navRow(context, R.drawable.ic_design_palette, "外观", null, null) {}
        assertEquals(Ui.dp(context, Design.NAV_ROW_HEIGHT_DP), row.minimumHeight)
        val tile = row.getChildAt(0)
        assertEquals(Ui.dp(context, Design.ICON_TILE_DP), tile.layoutParams.width)
        assertEquals(Ui.dp(context, Design.ICON_TILE_DP), tile.layoutParams.height)
    }

    @Test
    fun aValueRowShowsTheValueUnderTheTitleAndADropdown() {
        val parent = LinearLayout(context)
        val value = Ui.valueRow(parent, context, "主题", "浅色") {}
        assertEquals("浅色", value.text.toString())
        val row = parent.getChildAt(0) as LinearLayout
        assertEquals(Ui.dp(context, Design.ROW_MIN_HEIGHT_DP), row.minimumHeight)
        val texts = row.getChildAt(0) as LinearLayout
        assertEquals(2, texts.childCount)
        assertTrue(row.getChildAt(1) is android.widget.ImageView)
        assertTrue(row.hasOnClickListeners())
    }

    @Test
    fun aSwitchRowTogglesTheDesignSwitch() {
        val changes = mutableListOf<Boolean>()
        val row = Ui.switchRow(context, "开关", null, false) { changes.add(it) }
        val sw = descendants(row).filterIsInstance<DesignSwitch>().single()
        assertEquals("开关", sw.contentDescription)
        row.performClick()
        assertTrue(sw.isChecked)
        assertEquals(listOf(true), changes)
        row.performClick()
        assertFalse(sw.isChecked)
        assertEquals(listOf(true, false), changes)
    }

    @Test
    fun aSegmentedChoiceWritesImmediatelyWithoutADialog() {
        SettingsStore(app).raw().edit().clear().commit()
        val intent = Intent(app, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_PAGE, SettingPage.APPEARANCE.name)
        val screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val segment = descendants(screen.findViewById(android.R.id.content))
            .filterIsInstance<DesignSegmented>()
            .first { descendants(it).any { view -> view is TextView && view.text.toString() == "原始按键" } }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ShadowDialog.getLatestDialog())
        descendants(segment).first { it is TextView && it.text.toString() == "原始按键" }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            "raw",
            SettingsStore(screen).raw().getString(SettingKeys.AppearanceTsfPreeditStyle.STORAGE, null)
        )
        assertNull(ShadowDialog.getLatestDialog())
    }

    @Test
    fun aSegmentedChoiceTellsAScreenReaderWhichOneIsOn() {
        val choice = DesignSegmented(context)
        fun selected() = (0 until choice.childCount).map { choice.getChildAt(it).isSelected }

        choice.show(listOf("关", "单码", "双码"), 1) {}
        assertEquals(listOf(false, true, false), selected())

        choice.select(2)
        assertEquals(listOf(false, false, true), selected())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class DesignSystemTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun open(page: SettingPage? = null, anchor: String? = null): SettingsActivity {
        SettingsStore(app).raw().edit().clear().commit()
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        if (anchor != null) intent.putExtra(SettingsActivity.EXTRA_ANCHOR, anchor)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
            .also { shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test
    fun theSettingsHomeHasTheBrandTheSearchPillAndNavRows() {
        val screen = open()
        val brand = descendants(screen.findViewById(android.R.id.content))
            .filterIsInstance<TextView>()
            .first { it.text.toString() == app.getString(R.string.product_name) }
        assertEquals(screen.sp(Design.BRAND_TEXT_SP), brand.textSize, 0.01f)
        val field = screen.findViewById<EditText>(R.id.settings_search)
        assertNotNull(field)
        val pill = field.parent as View
        assertEquals(Ui.dp(screen, Design.SEARCH_HEIGHT_DP), pill.minimumHeight)
        val tiles = descendants(screen.findViewById(android.R.id.content))
            .filter { it is LinearLayout && it.minimumHeight == Ui.dp(screen, Design.NAV_ROW_HEIGHT_DP) }
            .toList()
        assertEquals(DesignPages.all.size, tiles.size)
    }

    @Test
    fun theSettingsHomeIsTheDesignHomeWithTheTryButton() {
        val screen = open()
        assertEquals(View.GONE, screen.findViewById<View>(R.id.toolbar).visibility)
        val shown = descendants(screen.findViewById(android.R.id.content))
            .filterIsInstance<TextView>()
            .map { it.text.toString() }
            .toList()
        assertTrue(shown.toString(), screen.getString(R.string.design_page_input_summary) in shown)
        assertTrue(shown.toString(), screen.getString(R.string.settings_group_input) in shown)
        val fab = descendants(screen.findViewById(android.R.id.content))
            .firstOrNull { it.contentDescription?.toString() == screen.getString(R.string.home_try_button) }
        assertNotNull(fab)
        fab!!.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(
            HomeActivity::class.java.name,
            shadowOf(screen).nextStartedActivity?.component?.className
        )
    }

    @Test
    fun theSearchAndTrialFieldsShareAThinCursorInTheThemeColour() {
        val home = open()
        val trial = Robolectric.buildActivity(HomeActivity::class.java).setup().get()
        for (field in listOf<EditText>(home.findViewById(R.id.settings_search), trial.findViewById(R.id.test_input))) {
            val cursor = checkNotNull(field.textCursorDrawable) as GradientDrawable
            assertEquals(Ui.dp(field.context, 2f), cursor.intrinsicWidth)
            assertEquals(Design.colors(field.context).primary, checkNotNull(cursor.color).defaultColor)
        }
    }

    @Test
    fun theSearchFieldCanBeClearedAndBringsBackTheCategories() {
        val screen = open()
        val field = screen.findViewById<EditText>(R.id.settings_search)
        field.setText("长按震动时长")
        shadowOf(Looper.getMainLooper()).idle()
        val clear = descendants(screen.findViewById(android.R.id.content))
            .first { it.contentDescription?.toString() == screen.getString(R.string.search_clear) }
        assertEquals(View.VISIBLE, clear.visibility)
        clear.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("", field.text.toString())
        assertEquals(View.GONE, clear.visibility)
        val shown = descendants(screen.findViewById(android.R.id.content))
            .filterIsInstance<TextView>()
            .map { it.text.toString() }
            .toList()
        assertTrue(shown.toString(), screen.getString(R.string.design_page_input_summary) in shown)
    }

    @Test
    fun aPageStartsWithItsLargeTitleAndShowsTheBarTitleOnlyWhenScrolled() {
        val screen = open(SettingPage.APPEARANCE)
        val content = screen.findViewById<ViewGroup>(R.id.settings_content)
        val pageTitle = screen.resources.getStringArray(R.array.setting_pages)[SettingPage.APPEARANCE.ordinal]
        val title = descendants(content).filterIsInstance<TextView>()
            .first {
                it.text.toString() == pageTitle &&
                    kotlin.math.abs(it.textSize - screen.sp(Design.TITLE_LARGE_SP)) < 0.01f
            }
        assertEquals(pageTitle, title.text.toString())
        val toolbar = screen.findViewById<com.google.android.material.appbar.MaterialToolbar>(R.id.toolbar)
        val barTitle = descendants(toolbar).filterIsInstance<TextView>()
            .single { it.text.toString() == toolbar.title.toString() }
        assertEquals(0f, barTitle.alpha, 0.01f)
        screen.findViewById<android.widget.ScrollView>(R.id.settings_scroll).scrollTo(0, Ui.dp(screen, 60f))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1f, barTitle.alpha, 0.01f)
    }

    private fun openDesign(id: String): SettingsActivity {
        SettingsStore(app).raw().edit().clear().commit()
        val intent = Intent(app, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, id)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
            .also { shadowOf(Looper.getMainLooper()).idle() }
    }

    private fun shownTexts(screen: SettingsActivity): List<String> =
        descendants(screen.findViewById(android.R.id.content))
            .filterIsInstance<TextView>()
            .map { it.text.toString() }
            .toList()

    @Test
    fun theInputPageShowsLanguageAndSchemeCardsInDesignOrder() {
        val screen = openDesign("input")
        val shown = shownTexts(screen)
        for (line in listOf("输入语言", "输入方案", "全拼", "双拼", "五笔", "注音", "nihao", "拼音", "输入纠错", "模糊音")) {
            assertTrue(shown.toString(), line in shown)
        }
        assertFalse("打字方案" in shown)
    }

    @Test
    fun choosingDoublePinyinShowsItsLayoutChips() {
        val screen = openDesign("input")
        val content = screen.findViewById<ViewGroup>(android.R.id.content)
        val cell = descendants(content).filterIsInstance<LinearLayout>().first { view ->
            val labels = descendants(view).filterIsInstance<TextView>().map { it.text.toString() }.toList()
            view.isClickable && labels.containsAll(listOf("双拼", "nihc"))
        }
        cell.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, SettingsStore(screen).raw().getInt(SettingKeys.InputSchema.STORAGE, -1))
        assertTrue("小鹤双拼" in shownTexts(screen))
    }

    @Test
    fun typoAndFuzzyPagesAreReachableAndMappedForSearch() {
        assertEquals("typo", DesignPages.pageOfKey(SettingKeys.QuanpinAutocorrectMarker.KEY)?.id)
        assertEquals("fuzzy", DesignPages.pageOfKey(SettingKeys.AndroidFuzzyRules.KEY)?.id)
        assertEquals(0, openDesign("typo").findViewById<View>(R.id.toolbar).visibility)
        assertTrue("乱序纠错" in shownTexts(openDesign("typo")))
        assertTrue("声母" in shownTexts(openDesign("fuzzy")))
    }

    @Test
    fun aPickRowOpensTheBottomSheetWithTheCurrentChoiceChecked() {
        val screen = open(SettingPage.LANGUAGE)
        val entry = LocalizedCatalog.entries(screen).single { it.key == SettingKeys.InputShuangpinSchema.KEY }
        val label = descendants(screen.findViewById(android.R.id.content)).filterIsInstance<TextView>()
            .first { it.text.toString() == entry.title }
        var row: View = label
        while (!row.hasOnClickListeners()) row = row.parent as View
        row.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        assertNotNull(dialog.listView)
        assertEquals(Gravity.BOTTOM, dialog.window!!.attributes.gravity)
        val adapter = dialog.listView.adapter
        assertTrue(adapter.count > 0)
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
