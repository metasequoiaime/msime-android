package app.msime.android.settings.ui

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.msime.android.R
import app.msime.android.settings.SettingCatalog
import app.msime.android.settings.SettingPage
import app.msime.android.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

private const val LICENCE_STATEMENT = "水杉输入法（msime-android）以 GPL-3.0-only 发布，许可全文在本页下方。\n" +
    "源代码：https://github.com/metasequoiaime/msime-android\n\n" +
    "界面与交互参考/改编自 fcitx5-android（LGPL-2.1-or-later，Copyright 2021-2026 Fcitx5 for Android Contributors），" +
    "仅使用其 Android 壳层设计；本项目对改编文件的改动按 GPL-3.0-only 发布。\n\n" +
    "输入引擎用 C++ 编写，算法移植自 MSIME-Windows（GPL-3.0）与 msime。移植自 msime 引擎的部分在上游按 MPL-2.0 发布" +
    "（没有附加 Exhibit B），随本应用按 GPL-3.0 分发。\n\n详见仓库 LICENSE 与 NOTICE.md。"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class SubtractionTest {
    private val context = RuntimeEnvironment.getApplication()

    private fun texts(view: View): List<String> = when {
        view.visibility != View.VISIBLE -> emptyList()
        view is TextView -> listOf(view.text.toString())
        view is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        else -> emptyList()
    }

    private fun shown(intent: Intent): List<String> {
        val screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper()
        return texts(screen.findViewById(R.id.settings_content))
    }

    @Test
    fun theSettingsHomeListsThePagesByHowOftenTheyAreNeeded() {
        val names = DesignPages.all.map { context.getString(it.titleRes) }.toSet()

        val listed = shown(Intent(context, SettingsActivity::class.java)).filter { it in names }

        assertEquals(
            listOf(
                "输入", "输入", "辅助码", "整句与联想", "翻译与英文候选", "快捷键", "词库",
                "外观", "皮肤", "工具栏", "语音输入", "手写识别板", "实用功能",
                "统计", "数据同步", "帮助", "关于", "反馈", "高级"
            ),
            listed
        )
    }

    @Test
    fun theLicencePageCarriesTheWholeStatementThatLeftTheHomePage() {
        val intent = Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DOCUMENT, DocumentPage.LICENSES)

        assertTrue(shown(intent).contains(LICENCE_STATEMENT))
    }

    private fun summary(key: String) = SettingCatalog.entries.first { it.key == key }.summary

    @Test
    fun aLineThatOnlyRepeatsTheNameIsGone() {
        val repeats = listOf(
            "appearance.font_size",
            "android.sound_mode",
            "android.haptic_mode",
            "android.expanded_grid_columns",
            "android.handwriting_stroke_width",
            "android.long_press_delay"
        )

        assertEquals(emptyList<String>(), repeats.filter { summary(it).isNotEmpty() })
    }

    @Test
    fun whatLeavesThePhoneIsStillSaid() {
        val kept = listOf(
            "general.cloud_candidates",
            "ai_assistant.enabled",
            "voice_input.polish_text",
            "voice_input.asr_provider",
            "utility.clipboard_history",
            "translation.provider"
        )

        assertEquals(emptyList<String>(), kept.filter { summary(it).isEmpty() })
    }

    @Test
    fun noGuidanceSendsAnyoneToAnEntryThatIsNoLongerThere() {
        val words = listOf(R.array.help_topics, R.array.faq_topics)
            .flatMap { context.resources.getStringArray(it).toList() } + context.getString(R.string.need_neural_model)
        val gone = listOf("启用输入法", "选择输入法", "首页「用户词库与快捷短语」", "在首页进「用户词库与快捷短语」", "在首页的「词典与模型」")

        assertEquals(emptyList<String>(), words.filter { text -> gone.any { it in text } })
    }

    @Test
    fun theGestureTipsThatLeftTheHomePageAreInTheHelp() {
        val help = context.resources.getStringArray(R.array.help_topics).joinToString("\n")

        for (tip in listOf("长按字母键", "下滑字母键", "长按候选", "空格上左右滑动")) assertTrue(tip, tip in help)
    }
}
