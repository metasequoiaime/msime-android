/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.R
import app.msime.android.clipboard.ClipboardHistory
import app.msime.android.home.StatisticsActivity
import app.msime.android.settings.ScriptDisplay
import app.msime.android.settings.SettingCatalog
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingPage
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ui.ExternalEntries
import app.msime.android.testing.permit
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class SettingsScreenTest {
    private lateinit var screen: SettingsActivity

    @After
    fun forgetTheConverter() {
        ScriptDisplay.converter = null
        ScriptDisplay.loader = null
    }

    private fun open(page: SettingPage? = null) {
        val intent = Intent(application, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page.name)
        screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
        idle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun views() = descendants(screen.findViewById(android.R.id.content))

    private fun texts() = views().filter { it.visibility == View.VISIBLE }.filterIsInstance<TextView>()
        .map { it.text.toString() }.toList()

    private fun label(title: String) = views().first { it is TextView && it.text.toString() == title }

    private fun switchBeside(title: String): CompoundButton =
        generateSequence(label(title).parent as View) { it.parent as View }
            .firstNotNullOf { row -> descendants(row).filterIsInstance<CompoundButton>().firstOrNull() }

    private fun flip(title: String) {
        switchBeside(title).toggle()
        idle()
    }

    private fun click(title: String) {
        views().filter { it is TextView && it.text.toString() == title }
            .flatMap { found -> generateSequence(found) { it.parent as? View } }
            .first { it.hasOnClickListeners() }
            .performClick()
        idle()
    }

    private fun search(query: String) {
        views().filterIsInstance<EditText>().first().setText(query)
        idle()
    }

    private fun answer(button: Int) {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        idle()
    }

    private fun enter(title: String, text: String) {
        click(title)
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        descendants(dialog.window!!.decorView).filterIsInstance<EditText>().first().setText(text)
        answer(DialogInterface.BUTTON_POSITIVE)
    }

    private fun history() = ClipboardHistory(application).entries()

    @Test
    fun theFirstScreenListsOnlyTheCategories() {
        open()
        val shown = texts()
        assertTrue(shown.toString(), shown.containsAll(listOf("输入", "外观", "皮肤", "工具栏", "关于", "反馈")))
        assertFalse("双拼方案" in shown)
        assertTrue("语音输入" in shown)
        assertFalse("识别服务商" in shown)
    }

    @Test
    fun everySettingWithAPageIsOnThatPageWithoutScreenCode() {
        for (page in SettingPage.values()) {
            val entries = SettingCatalog.entries.filter { it.page == page }
            if (entries.isEmpty()) continue
            open(page)
            val shown = texts()
            for (entry in entries) assertTrue("${page.name} ${entry.title}", entry.title in shown)
        }
    }

    @Test
    fun aSearchResultNamesItsCategoryAndOpensItsPage() {
        open()
        search("双拼")
        assertTrue("双拼方案" in texts())
        assertTrue(texts().toString(), "输入" in texts())
        click("双拼方案")
        val started = shadowOf(screen).nextStartedActivity
        assertEquals("input", started.getStringExtra(SettingsActivity.EXTRA_DESIGN_PAGE))
        assertEquals("input.shuangpin_schema", started.getStringExtra(SettingsActivity.EXTRA_ANCHOR))
        screen = Robolectric.buildActivity(SettingsActivity::class.java, started).setup().visible().get()
        idle()
        assertTrue(texts().toString(), "小鹤双拼" in texts())
    }

    @Test
    fun aSearchReachesWhatTheCurrentSchemeHidesAndWhatLivesOnAnotherScreen() {
        for (query in listOf("开始录音时震动", "检查更新", "自定义双拼方案")) {
            open()
            search(query)
            val rows = views().filter { it is TextView && it !is EditText }.map { (it as TextView).text.toString() }
            assertTrue("$query: ${texts()}", query in rows.toList())
        }
        for ((anchor, shown) in listOf("input.japanese_schema" to "日语", "input.wubi_z_mode" to "五笔")) {
            val intent = Intent(application, SettingsActivity::class.java)
                .putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, "input")
                .putExtra(SettingsActivity.EXTRA_ANCHOR, anchor)
            screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().visible().get()
            idle()
            val title = SettingCatalog.entries.single { it.key == anchor }.title
            assertTrue(
                "$shown: ${texts()}",
                views().any {
                    it is TextView && it.text.toString() == title && it.isShown
                }
            )
        }
    }

    @Test
    fun aSearchWithNoMatchSaysSoAndClearingItRestoresTheCategories() {
        open()
        search("abcxyz")
        assertTrue("没有找到" in texts())
        search("")
        assertTrue("输入" in texts() && "外观" in texts())
        assertFalse("没有找到" in texts())
    }

    @Test
    fun switchesWriteThePublishedKeys() {
        open(SettingPage.CANDIDATES)
        flip("记住常用词")
        open(SettingPage.LANGUAGE)
        click("繁体")
        assertFalse(settingsPreferences().getBoolean("opt_learning", true))
        assertTrue(settingsPreferences().getBoolean("opt_traditional", false))
    }

    @Test
    fun aPickedChoiceIsStoredAsItsPublishedValue() {
        open(SettingPage.LANGUAGE)
        click("双拼方案")
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        shadowOf(dialog.listView).performItemClick(3)
        idle()
        assertEquals(3, settingsPreferences().getInt("shuangpin_scheme", -1))
        assertTrue("微软双拼" in texts())
    }

    @Test
    fun turningRecordingOffAsksBeforeClearing() {
        SettingsStore(application).setBool(SettingKeys.UtilityClipboardHistory.STORAGE, true)
        ClipboardHistory(application).add(permit, "记下的内容")
        open(SettingPage.DATA)
        flip("记录剪贴板历史")
        answer(DialogInterface.BUTTON_NEGATIVE)
        assertTrue(switchBeside("记录剪贴板历史").isChecked)
        assertTrue(settingsPreferences().getBoolean("utility.clipboard_history", true))
        assertEquals(listOf("记下的内容"), history())

        flip("记录剪贴板历史")
        answer(DialogInterface.BUTTON_POSITIVE)
        assertFalse(settingsPreferences().getBoolean("utility.clipboard_history", true))
        assertEquals(emptyList<String>(), history())
    }

    @Test
    fun pickingAColourStopsFollowingTheSystem() {
        open(SettingPage.APPEARANCE)
        click("手选主题色")
        shadowOf((ShadowDialog.getLatestDialog() as AlertDialog).listView).performItemClick(1)
        idle()
        assertEquals(0xFF1A73E8.toInt(), settingsPreferences().getInt("theme_seed", 0))
        assertFalse(settingsPreferences().getBoolean("theme_auto", true))
    }

    @Test
    fun aProxyAddressIsStoredNormalisedOrRefused() {
        open(SettingPage.ONLINE)
        fun enter(text: String) {
            click("代理地址")
            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            descendants(dialog.window!!.decorView).filterIsInstance<EditText>().first().setText(text)
            answer(DialogInterface.BUTTON_POSITIVE)
        }
        enter("http://proxy.lan:8080/")
        assertEquals("proxy.lan:8080", settingsPreferences().getString("network.proxy_server", ""))
        enter("socks5://127.0.0.1:1080")
        assertEquals("proxy.lan:8080", settingsPreferences().getString("network.proxy_server", ""))
    }

    @Test
    fun aShortcutAnotherActionUsesIsNotSaved() {
        open(SettingPage.HARDWARE)
        fun stored() = settingsPreferences().getString("keybindings.toggle_full_width", null)
        enter("全半角快捷键", "Ctrl+Period")
        assertEquals(null, stored())
        enter("全半角快捷键", "Alt+Period")
        assertEquals(null, stored())
        enter("全半角快捷键", "Ctrl+Shift+KeyG")
        assertEquals("Ctrl+Shift+KeyG", stored())
    }

    @Test
    fun aFixedShortcutCannotBeSwitchedOnOverABoundOne() {
        settingsPreferences().edit()
            .putString("keybindings.toggle_punctuation", "Ctrl+Shift+KeyF")
            .putBoolean("keybindings.toggle_character_set_ctrl_shift_f", false)
            .commit()
        open(SettingPage.HARDWARE)
        flip("Ctrl+Shift+F 切换简繁")
        assertFalse(switchBeside("Ctrl+Shift+F 切换简繁").isChecked)
        assertFalse(settingsPreferences().getBoolean("keybindings.toggle_character_set_ctrl_shift_f", true))
    }

    @Test
    fun theStatisticsRowOpensThePageThatShowsAndClearsTheCounts() {
        open(SettingPage.DATA)
        click("输入统计")

        assertEquals(StatisticsActivity::class.java.name, shadowOf(screen).nextStartedActivity.component?.className)
        assertFalse("清空统计" in texts())
    }

    @Test
    fun everyDeclaredSettingsEntryOpensFromItsPage() {
        val entries = ExternalEntries.load(application)
        assertEquals(
            setOf(
                "DictionaryActivity",
                "UpdateActivity",
                "PacksActivity",
                "NineKeyMarksActivity",
                "StatisticsActivity",
                "OptionalResourcesActivity",
                "JapaneseDictionaryEntry",
                "DiagnosticLogActivity",
                "VimAppsActivity",
                "ToolbarSettingsActivity",
                "CredentialResetActivity",
                "SwipeSymbolsActivity",
                "TranslationFileActivity",
                "AiAccountActivity",
                "ShuangpinLayoutsActivity",
                "HelpcodeTablesActivity",
                "WubiTablesActivity",
                "BackupActivity",
                "SyncActivity",
                "VoiceCheckActivity",
                "ReleasedDataActivity",
                "SkinsActivity"
            ),
            entries.map { it.component.className.substringAfterLast('.') }.toSet()
        )
        for (entry in entries) {
            open(entry.item.page)
            click(entry.item.title)
            assertEquals(entry.component, shadowOf(screen).nextStartedActivity.component)
        }
    }

    @Test
    fun everySectionNameIsAResourceSoItFollowsTheInterfaceLanguage() {
        val packages = application.packageManager
        val query = Intent(ExternalEntries.ACTION).setPackage(application.packageName)
        val spelled = packages.queryIntentActivities(query, PackageManager.GET_META_DATA)
            .map { it.activityInfo }
            .filter { it.metaData.getInt("app.msime.android.settings.SECTION") == 0 }
            .map { it.name.substringAfterLast('.') }
        assertEquals(emptyList<String>(), spelled)
    }

    @Test
    @Config(qualifiers = "en")
    fun englishSettingsNameEverySectionInEnglish() {
        val sections = ExternalEntries.load(application).map { it.section }
        assertTrue(sections.isNotEmpty())
        assertEquals(emptyList<String>(), sections.filter { section -> section.any { it in '一'..'鿿' } })
    }

    @Test
    fun aPageEntryNamedByAResourceKeepsItsSectionTitle() {
        open(SettingPage.DATA)
        assertTrue(application.getString(R.string.entry_section_privacy) in texts())
        assertTrue(application.getString(R.string.entry_section_addons) in texts())
    }

    @Test
    fun openingSettingsInTraditionalLoadsTheConverterOnceAndOffTheMainThread() {
        val loaded = CountDownLatch(1)
        var thread: Thread? = null
        var loads = 0
        ScriptDisplay.loader = {
            loads += 1
            thread = Thread.currentThread()
            val convert = { text: String -> text.replace("输入", "輸入") }
            loaded.countDown()
            convert
        }
        settingsPreferences().edit().putBoolean("appearance.settings_traditional", true).commit()
        open(SettingPage.LANGUAGE)
        assertTrue(loaded.await(60, TimeUnit.SECONDS))
        while (ScriptDisplay.converter == null) Thread.sleep(1)
        open(SettingPage.LANGUAGE)
        assertEquals(1, loads)
        assertFalse(thread === Looper.getMainLooper().thread)
        assertTrue(texts().toString(), texts().any { "輸入" in it })
    }

    @Test
    fun everyListedEntryBelongsToATitledSection() {
        val entries = ExternalEntries.load(application)
        assertTrue(entries.isNotEmpty())
        assertEquals(emptyList<String>(), entries.filter { it.section.isBlank() }.map { it.component.className })
    }

    @Test
    fun simplifiedSettingsNeverLoadTheConverter() {
        var loads = 0
        ScriptDisplay.loader = {
            loads += 1
            val same = { text: String -> text }
            same
        }
        open(SettingPage.LANGUAGE)
        assertEquals(0, loads)
    }

    @Test
    fun traditionalDisplayChangesOnlyWhatIsShown() {
        ScriptDisplay.converter = { it.replace("设置", "設置").replace("常用词", "常用詞") }
        settingsPreferences().edit().putBoolean("appearance.settings_traditional", true).commit()
        open(SettingPage.CANDIDATES)
        assertTrue(texts().toString(), "记住常用詞" in texts())
        flip("记住常用詞")
        assertFalse(settingsPreferences().getBoolean("opt_learning", true))
    }

    @Test
    fun withoutTheSwitchNothingIsConverted() {
        ScriptDisplay.converter = { "x" }
        open(SettingPage.CANDIDATES)
        assertTrue("记住常用词" in texts())
    }

    private val version get() = screen.packageManager.getPackageInfo(screen.packageName, 0).versionName

    @Test
    fun theAboutPageNamesTheVersionAndOpensLicencesOffline() {
        open(SettingPage.ABOUT)
        assertTrue(texts().any { it.startsWith(version) })
        click("开源许可与致谢")
        val started = shadowOf(screen).nextStartedActivity
        assertEquals("licenses", started.getStringExtra(SettingsActivity.EXTRA_DOCUMENT))
        val intent = Intent(application, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DOCUMENT, "licenses")
        screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
        idle()
        val shown = texts().joinToString("\n")
        for (part in listOf("noto_sans_sc_regular.ttf", "OFL-1.1", "GNU LESSER GENERAL PUBLIC LICENSE")) {
            assertTrue(part, part in shown)
        }
    }

    @Test
    fun theHelpAndFeedbackRowsOfTheAboutPageOpenWhatTheyName() {
        open(SettingPage.ABOUT)
        fun opened(title: String): Intent {
            click(title)
            return shadowOf(screen).nextStartedActivity
        }
        assertEquals("help", opened("快速上手").getStringExtra(SettingsActivity.EXTRA_DOCUMENT))
        assertEquals("privacy", opened("隐私与联网").getStringExtra(SettingsActivity.EXTRA_DOCUMENT))
        for ((title, address) in listOf(
            "使用文档" to "https://github.com/metasequoiaime/msime-android#readme",
            "问题与建议" to "https://github.com/metasequoiaime/msime-android/issues",
            "Telegram 群组" to "https://t.me/msimegroup",
            "官网" to "https://msime.app/"
        )) {
            val started = opened(title)
            assertEquals(title, Intent.ACTION_VIEW, started.action)
            assertEquals(title, address, started.dataString)
        }
        click("QQ 交流群")
        val clipboard = screen.getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("829919142", clipboard.primaryClip!!.getItemAt(0).text.toString())
    }

    @Test
    fun copiedDiagnosticsNameVersionSystemAndSchemeOnly() {
        settingsPreferences().edit().putString("quick_phrases", "zz\tsecret phrase").commit()
        open(SettingPage.ABOUT)
        click("复制诊断信息")
        val clipboard = screen.getSystemService(android.content.ClipboardManager::class.java)
        val copied = clipboard.primaryClip!!.getItemAt(0).text.toString()
        assertTrue(copied, version in copied && "Android" in copied && "全拼" in copied)
        assertFalse("secret" in copied)
    }

    @Test
    fun aPendingFontImportSurvivesARebuildOfThePage() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val field = SettingsActivity::class.java.getDeclaredField("importing").also { it.isAccessible = true }
        val entry = SettingCatalog.entries.first { it.page != null }
        field.set(controller.get(), entry)
        controller.recreate()

        assertEquals(entry, field.get(controller.get()))
    }

    @Test
    fun thePageIsRebuiltWhenTheScriptOfTheSettingsChangedWhileItWasAway() {
        val controller = Robolectric.buildActivity(SettingsActivity::class.java).setup()
        val first = controller.get()
        controller.pause().stop()
        ScriptDisplay.converter = { it }
        SettingsStore(application).setBool(SettingKeys.AppearanceSettingsTraditional.STORAGE, true)
        controller.restart().start().resume()
        idle()

        assertNotSame(first, controller.get())
    }
}
