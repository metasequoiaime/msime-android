package app.msime.android.settings.ui

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import app.msime.android.R
import app.msime.android.settings.BooleanSetting
import app.msime.android.settings.SettingCatalog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import app.msime.android.settings.read
import com.google.android.material.chip.Chip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val LONGEST_DESCRIPTION = 24

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class GroupedRowsTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val store get() = SettingsStore(app)
    private val tail = SettingKeys.HelpcodeShuangpinHelpcode
    private val attached = SettingKeys.HelpcodeShuangpinHelpcodeDirect
    private val mid = SettingKeys.HelpcodeShuangpinMidSentenceHelpcode
    private val direct = SettingKeys.HelpcodeShuangpinDirectHelpcode

    @Before
    fun fresh() {
        store.raw().edit().clear().commit()
        listOf(tail, mid, direct, SettingKeys.HelpcodeQuanpinHelpcode).forEach { put(it, false) }
    }

    private fun put(setting: BooleanSetting, value: Boolean) = store.setBool(setting.storage, value)

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun open(id: String?, anchor: String? = null): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java)
        if (id != null) intent.putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, id)
        if (anchor != null) intent.putExtra(SettingsActivity.EXTRA_ANCHOR, anchor)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get().also { idle() }
    }

    private fun seen(view: View): Sequence<View> = sequence {
        if (view.visibility != View.VISIBLE) return@sequence
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(seen(view.getChildAt(i)))
    }

    private fun SettingsActivity.views() = seen(findViewById(R.id.settings_content))

    private fun SettingsActivity.texts() = views().filterIsInstance<TextView>().map { "${it.text}" }.toList()

    private fun SettingsActivity.chips() = views().filterIsInstance<Chip>()
        .filterNot { "paging_helpcode" in "${it.tag}" }
        .map { "${it.text}" }
        .toList()

    private fun SettingsActivity.chip(key: String) = views().filterIsInstance<Chip>().first { it.tag == key }

    private fun SettingsActivity.choose(row: String, mode: String) {
        val holder = views().filterIsInstance<ViewGroup>().first { group ->
            (group.getChildAt(0) as? TextView)?.text?.toString() == row
        }
        seen(holder).filterIsInstance<TextView>().first { "${it.text}" == mode }.performClick()
        idle()
    }

    private fun modes() = listOf(tail, attached, mid, direct).map(store::read)

    @Test
    fun eachTrailingAndMidSentenceModeWritesItsOwnSwitches() {
        val page = open("helpcode")

        page.choose("末尾辅助码", "引导键式")
        assertEquals(listOf(true, false, false, false), modes())
        page.choose("末尾辅助码", "直接紧跟式")
        assertEquals(listOf(true, true, false, false), modes())
        page.choose("句中辅助码", "引导键式")
        assertEquals(listOf(true, true, true, false), modes())
        page.choose("句中辅助码", "直接紧跟式")
        assertEquals(listOf(false, true, false, true), modes())
        page.choose("末尾辅助码", "引导键式")
        assertEquals(listOf(true, false, false, false), modes())
        page.choose("末尾辅助码", "关")
        assertEquals(listOf(false, false, false, false), modes())
    }

    @Test
    fun onlyTheKeysTheChosenModeListensToAreShown() {
        val page = open("helpcode")
        assertEquals(emptyList<String>(), page.chips())
        assertFalse("候选显示辅助码" in page.texts().joinToString())

        page.choose("末尾辅助码", "引导键式")
        assertEquals(listOf("; 分号", "` 反引号", "A 大写字母"), page.chips())
        page.choose("末尾辅助码", "关")
        page.choose("句中辅助码", "引导键式")
        assertEquals(listOf("` 反引号", "; 分号", "A 大写字母"), page.chips())
        page.choose("句中辅助码", "直接紧跟式")
        assertEquals(listOf("/ 斜杠", "第二位大写"), page.chips())
    }

    @Test
    fun theSchemeIsChosenBesideTheSwitchThatUsesIt() {
        val page = open("helpcode")
        assertFalse("方案" in page.texts())

        page.choose("末尾辅助码", "直接紧跟式")

        assertTrue("方案" in page.texts())
        assertTrue("自然码" in page.texts())
    }

    @Test
    fun theLastLeadKeyCannotBeTurnedOffAndSaysSoOnlyWhenTried() {
        put(tail, true)
        put(attached, false)
        val page = open("helpcode")
        val semicolon = SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon
        val chip = page.chip(semicolon.KEY)
        assertTrue(chip.isEnabled)
        assertFalse(page.texts().any { "至少留一个" in it })

        chip.performClick()
        idle()

        assertTrue(chip.isChecked)
        assertTrue(store.read(semicolon))
        assertTrue(page.texts().any { "至少留一个" in it })

        page.chip(SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY).performClick()
        chip.performClick()
        idle()
        assertFalse(store.read(semicolon))
        assertFalse(page.texts().any { "至少留一个" in it })
    }

    @Test
    fun aPagingKeyThatTurnsNoPagesIsGreyAndTheRowSaysWhereToTurnItOn() {
        put(SettingKeys.HelpcodeQuanpinHelpcode, true)
        val page = open("helpcode")

        assertFalse(page.chip(SettingKeys.HelpcodePagingHelpcodeBrackets.KEY).isEnabled)
        assertTrue(page.chip(SettingKeys.HelpcodePagingHelpcodeTab.KEY).isEnabled)
        assertTrue(page.texts().any { "「快捷键」页" in it })
    }

    @Test
    fun aHiddenChoiceReachedFromSearchIsShownWithItsRow() {
        val page = open("helpcode", anchor = SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY)

        assertEquals(listOf("` 反引号"), page.chips())
        assertFalse(page.chip(SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY).isEnabled)
    }

    @Test
    fun shortcutsOfOneKindShareARowAndChordsAreDrawnAsKeys() {
        val page = open("shortcut")

        val language = SettingKeys.KeybindingsSwitchLanguageCtrl
        assertFalse(store.read(language))
        page.chip(language.KEY).performClick()
        idle()
        assertTrue(store.read(language))
        assertTrue("Ctrl + Alt + Space" in page.chips())
        assertTrue(page.texts().containsAll(listOf("Ctrl", "Shift", "E", "Space", ".")))
        assertFalse(page.texts().any { "KeyE" in it || "Period" in it })
    }

    @Test
    fun rowsThatWaitForASwitchOnTheSamePageStayAwayUntilItIsOn() {
        val page = open("ai")
        assertFalse("AI 候选位置" in page.texts())

        page.views().filter { it.contentDescription == "AI 联想" }.first().performClick()
        idle()

        assertTrue("AI 候选位置" in page.texts())
        assertTrue("AI 提示词 1" in page.texts())
        assertFalse("AI 提示词 2" in page.texts())
    }

    @Test
    fun aRowThatWaitsForAnotherPageStaysAndSaysWhereToGo() {
        val page = open("shortcut")

        assertTrue("Shift+回车上屏全拼" in page.texts())
        assertTrue(page.texts().any { "「输入」页" in it })
    }

    private fun assertTheHomeDescribesEveryPage(texts: List<String>) {
        for (page in DesignPages.all) {
            val row = texts.indexOfLast { it == app.getString(page.titleRes) }
            assertTrue(page.id, row >= 0)
            assertEquals(page.id, app.getString(page.summaryRes), texts[row + 1])
        }
    }

    @Test
    fun theHomeSaysWhatEachPageChanges() = assertTheHomeDescribesEveryPage(open(null).texts())

    @Test
    fun theHomeKeepsItsDescriptionsWhateverIsInUse() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        idle()
        controller.pause()
        store.setInt(SettingKeys.InputSchema.STORAGE, 2)
        put(SettingKeys.GeneralCandidateTranslations, true)
        ToolbarSettings(store).setToolbarItems(listOf("settings", "skin"))
        controller.resume()
        idle()

        assertTheHomeDescribesEveryPage(controller.get().texts())
        assertTheHomeDescribesEveryPage(open(null).texts())
    }

    @Test
    fun aDescriptionIsShortAndSaysMoreThanTheTitle() {
        val described = DesignPages.all.map { app.getString(it.titleRes) to app.getString(it.summaryRes) }
        for ((title, summary) in described) {
            assertFalse(title, summary.startsWith(title))
            assertTrue(summary, summary.length in 5..LONGEST_DESCRIPTION)
            assertFalse(summary, summary.endsWith("。"))
        }
        assertEquals(described.size, described.map { it.second }.toSet().size)
    }

    @Test
    fun theSentencePageIsNamedForSuggestionsAndListsThem() {
        val home = open(null).texts()
        assertTrue("整句与联想" in home)
        assertTrue("整句、下一个词、云候选、AI 联想" in home)
    }

    @Test
    fun aSearchStaysOnScreenWhenReturningToIt() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val home = controller.get()
        home.findViewById<EditText>(R.id.settings_search).setText("分号引导末尾")
        idle()
        controller.pause()
        put(tail, true)
        controller.resume()
        idle()

        assertTrue("分号引导末尾辅助码" in home.texts())
    }

    @Test
    fun aRowWithEveryKeyOffSaysWhatStillWorks() {
        put(tail, true)
        put(attached, false)
        put(SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon, false)
        put(SettingKeys.InputEnumerationCommaBackslash, false)
        put(SettingKeys.InputEnumerationCommaSlash, false)

        assertTrue(open("helpcode").texts().any { "仍按分号引导" in it })
        assertTrue(open("input").texts().any { "按反斜杠" in it })
    }

    @Test
    fun aChoiceReachedFromSearchSaysWhyItIsGrey() {
        val lead = open("helpcode", anchor = SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY)
        assertTrue(lead.texts().toString(), lead.texts().any { "末尾" in it && it.endsWith("后可用") })

        val paging = open("helpcode", anchor = SettingKeys.HelpcodePagingHelpcodeTab.KEY)
        assertFalse(paging.texts().any { "现在不翻页" in it })
        assertTrue(paging.texts().any { "辅助码" in it && it.endsWith("后可用") })
    }

    @Test
    fun pickingATrailingModeTakesOverFromTheMidSentenceOneEvenWhenBothWereStored() {
        put(tail, true)
        put(attached, false)
        put(direct, true)

        open("helpcode").choose("末尾辅助码", "直接紧跟式")

        assertEquals(listOf(true, true, false, false), modes())
    }

    @Test
    fun aSettingOfAnotherSchemeReachedFromSearchIsOnThePage() {
        for (key in listOf(
            SettingKeys.InputWubiZMode.KEY,
            SettingKeys.InputJapaneseEditByKana.KEY
        )) {
            val title = SettingCatalog.entries.single { it.key == key }.title
            assertFalse(title, title in open("input").texts())
            assertTrue(title, title in open("input", anchor = key).texts())
        }
    }
}
