/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings.ui

import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.R
import app.msime.android.neural.NEURAL_MODEL
import app.msime.android.neural.NEURAL_MODEL_FILE
import app.msime.android.settings.SecretKeys
import app.msime.android.settings.SettingCatalog
import app.msime.android.settings.SettingFacts
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingNeeds
import app.msime.android.settings.SettingPage
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.skin.Look
import app.msime.android.skin.SkinChoice
import app.msime.android.skin.SkinDesign
import app.msime.android.skin.SkinLibrary
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

private const val SHUANGPIN = 1
private const val WUBI = 2
private const val LINEAR = 3

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class SettingNeedsTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private val entries = SettingCatalog.entries.associateBy { it.key }

    private val skin = "custom skin" to true

    private class Case(
        val key: String,
        val unmet: Map<String, Any>,
        val said: String,
        val met: Map<String, Any>?,
        val hidden: Boolean = false
    )

    private fun on(key: String) = key to true

    private fun off(key: String) = key to false

    private fun cases(): List<Case> {
        val master = SettingKeys.UtilityMixedCandidates.KEY
        val direct = SettingKeys.HelpcodeShuangpinDirectHelpcode.KEY
        val tail = SettingKeys.HelpcodeShuangpinHelpcode.KEY
        val attached = SettingKeys.HelpcodeShuangpinHelpcodeDirect.KEY
        val mid = SettingKeys.HelpcodeShuangpinMidSentenceHelpcode.KEY
        val slash = SettingKeys.HelpcodeShuangpinDirectHelpcodeSlash.KEY
        val uppercase = SettingKeys.HelpcodeShuangpinDirectHelpcodeUppercase.KEY
        val scheme = SettingKeys.InputSchema.KEY
        val provider = SettingKeys.VoiceInputAsrProvider.KEY
        val border = SettingKeys.AndroidKeyBorder.KEY
        val quoting = SettingKeys.InputSecondThirdSemicolonQuote.KEY
        val spacing = SettingKeys.InputChineseAsciiSpacing.KEY
        val datesMixed = SettingKeys.UtilityDateTimeCandidates.KEY
        val translations = SettingKeys.GeneralCandidateTranslations.KEY
        val skinned = listOf(
            SettingKeys.AppearanceFirstCandidateBackground.KEY,
            SettingKeys.AndroidKeyRadius.KEY,
            border
        ).map { Case(it, mapOf(skin), "自定义皮肤", emptyMap()) } + Case(
            SettingKeys.AndroidKeyBorderStroke.KEY,
            mapOf(skin, on(border)),
            "自定义皮肤",
            mapOf(on(border))
        )
        val mixed = listOf(
            SettingKeys.GeneralCnEnMixedInput.KEY,
            SettingKeys.GeneralCnEnMixedInputMinChars.KEY,
            SettingKeys.GeneralCnEnMixedInputFirstPageCount.KEY,
            SettingKeys.GeneralEmojiMixedInput.KEY,
            SettingKeys.GeneralKaomojiMixedInput.KEY,
            SettingKeys.GeneralSymbolMixedInput.KEY,
            datesMixed,
            SettingKeys.UtilityDateTimeMenu.KEY,
            SettingKeys.UtilityQuickPhraseCandidates.KEY,
            SettingKeys.UtilityQuickPhraseFrequency.KEY,
            SettingKeys.AndroidNineKeyEnglish.KEY
        ).map { Case(it, mapOf(off(master)), "候选混输总开关", emptyMap()) }
        val s2 = mapOf(on(tail), off(attached))
        val overridden = listOf(
            attached,
            SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY,
            SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon.KEY,
            SettingKeys.HelpcodeShuangpinHelpcodeTriggerUppercase.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeBacktick.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeSemicolon.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeUppercase.KEY
        ).map { Case(it, mapOf(on(direct)), "双拼直接辅助码", null) }
        val triggers = listOf(
            SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY,
            SettingKeys.HelpcodeShuangpinHelpcodeTriggerUppercase.KEY
        ).map { Case(it, mapOf(on(tail)), "末尾辅助码紧跟音节", s2) }
        val midTriggers = listOf(
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeBacktick.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeSemicolon.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeUppercase.KEY
        ).map { Case(it, emptyMap(), "双拼句中辅助码", mapOf(on(mid))) }
        val wubi = listOf(
            SettingKeys.InputWubiSchema.KEY,
            SettingKeys.InputWubiFourCodeAutoCommit.KEY,
            SettingKeys.InputWubiMixedPinyin.KEY,
            SettingKeys.InputWubiZMode.KEY,
            SettingKeys.FrequencyAdjustmentWubiMode.KEY
        ).map { Case(it, emptyMap(), "五笔", mapOf(scheme to WUBI), hidden = true) }
        val vibration = SettingKeys.AndroidVibrateAmplitude.KEY
        val silenced = SettingKeys.AndroidHapticMode.KEY to SettingsStore.FEEDBACK_DISABLED
        val timed = SettingKeys.AndroidVibrateMs.KEY to 20
        val muted = listOf(SettingKeys.AndroidVibrateMs.KEY, SettingKeys.AndroidVibrateLongMs.KEY, vibration).map {
            Case(it, mapOf(silenced, timed), "按键震动", mapOf(timed))
        }
        val fifth = SettingKeys.InputWubiFifthCodeTopCommit.KEY
        val pinyinMixed = on(SettingKeys.InputWubiMixedPinyin.KEY)
        val pinyinAlone = off(SettingKeys.InputWubiMixedPinyin.KEY)
        val fifthCode = listOf(
            Case(fifth, emptyMap(), "五笔", mapOf(scheme to WUBI, pinyinMixed), hidden = true),
            Case(fifth, mapOf(scheme to WUBI, pinyinAlone), "五笔拼音混输", mapOf(scheme to WUBI, pinyinMixed))
        )
        val language = SettingKeys.VoiceInputLanguage.KEY
        val preedit = SettingKeys.AppearanceCandidateWindowPreeditShuangpinQuanpin.KEY
        val inlinePreedit = SettingKeys.AppearanceTsfPreeditShuangpinQuanpin.KEY
        val hint = SettingKeys.InputWubiCodeHint.KEY
        val codeHint = listOf(
            Case(hint, emptyMap(), "五笔", mapOf(scheme to WUBI, pinyinMixed), hidden = true),
            Case(hint, mapOf(scheme to WUBI, pinyinAlone), "五笔拼音混输", mapOf(scheme to WUBI, pinyinMixed))
        )
        val quanpinCodes = on(SettingKeys.HelpcodeQuanpinHelpcode.KEY)
        val qpShown = SettingKeys.HelpcodeShowQpHelpcodeInCandidateWindow.KEY
        val spShown = SettingKeys.HelpcodeShowSpHelpcodeInCandidateWindow.KEY
        val commentedHelpcodes = listOf(
            Case(qpShown, mapOf(on(tail)), "全拼辅助码", mapOf(quanpinCodes)),
            Case(spShown, mapOf(quanpinCodes), "辅助码", mapOf(on(tail))),
            Case(spShown, emptyMap(), "辅助码", mapOf(on(mid))),
            Case(spShown, emptyMap(), "辅助码", mapOf(on(direct)))
        )
        val brackets = on(SettingKeys.GeneralPagingBrackets.KEY)
        val paged = listOf(
            SettingKeys.HelpcodePagingHelpcodeMinusEqual.KEY to SettingKeys.GeneralPagingMinusEqual.KEY,
            SettingKeys.HelpcodePagingHelpcodeCommaPeriod.KEY to SettingKeys.GeneralPagingCommaPeriod.KEY,
            SettingKeys.HelpcodePagingHelpcodeBrackets.KEY to SettingKeys.GeneralPagingBrackets.KEY,
            SettingKeys.HelpcodePagingHelpcodeTab.KEY to SettingKeys.GeneralPagingTab.KEY,
            SettingKeys.HelpcodePagingHelpcodePageUpDown.KEY to SettingKeys.GeneralPagingPageUpDown.KEY
        ).flatMap { (key, turning) ->
            listOf(
                Case(key, mapOf(quanpinCodes, off(turning)), "翻页", mapOf(quanpinCodes, on(turning))),
                Case(key, mapOf(brackets, on(turning)), "辅助码", mapOf(brackets, on(turning), quanpinCodes)),
                Case(key, mapOf(brackets, on(turning)), "辅助码", mapOf(brackets, on(turning), on(tail))),
                Case(key, mapOf(brackets, on(turning)), "辅助码", mapOf(brackets, on(turning), on(direct)))
            )
        }
        val learning = off(SettingKeys.AndroidLearning.KEY)
        val trigger = SettingKeys.FrequencyAdjustmentTriggerCount.KEY
        val wubiRanking = SettingKeys.FrequencyAdjustmentWubiMode.KEY
        val unranked = mapOf(
            SettingKeys.FrequencyAdjustmentMode.KEY to 0,
            SettingKeys.FrequencyAdjustmentJapaneseMode.KEY to 0
        )
        val unlearned = listOf(
            Case(SettingKeys.FrequencyAdjustmentJapaneseMode.KEY, mapOf(learning), "记住常用词", emptyMap()),
            Case(wubiRanking, mapOf(scheme to WUBI, learning), "记住常用词", mapOf(scheme to WUBI)),
            Case(trigger, unranked, "关闭", unranked + (wubiRanking to 1))
        )
        val polish = SettingKeys.VoiceInputPolishEndpoint.KEY
        val polishing = on(SettingKeys.VoiceInputPolishText.KEY)
        val addresses = listOf(
            Case(
                SettingKeys.VoiceInputPolishThinking.KEY,
                mapOf(polishing, polish to "api.openai.com/v1/chat/completions"),
                "DeepSeek",
                mapOf(polishing, polish to "api.deepseek.com/chat/completions")
            )
        )
        val grouped = codeHint + commentedHelpcodes + paged + unlearned + addresses + skinned + mixed
        return grouped + switchedOn(translations) + chosenServices(provider) + overridden + triggers + midTriggers +
            wubi +
            muted +
            fifthCode +
            listOf(
                Case(SettingKeys.AndroidKeyBorderStroke.KEY, mapOf(off(border)), "按键边框", mapOf(on(border))),
                Case(
                    SettingKeys.AndroidShiftCornerHint.KEY,
                    mapOf(off(SettingKeys.AndroidKeyCornerHints.KEY)),
                    "键面显示符号",
                    mapOf(on(SettingKeys.AndroidKeyCornerHints.KEY))
                ),
                Case(vibration, emptyMap(), "按键震动时长", mapOf(SettingKeys.AndroidVibrateMs.KEY to 20)),
                Case(vibration, emptyMap(), "长按震动时长", mapOf(SettingKeys.AndroidVibrateLongMs.KEY to 20)),
                Case("voice_input.asr_token_groq", emptyMap(), "识别服务商", mapOf(provider to "groq"), hidden = true),
                Case(
                    SecretKeys.VoiceInputAsrAppKey.KEY,
                    emptyMap(),
                    "识别服务商",
                    mapOf(provider to "doubao", SettingKeys.VoiceInputDoubaoAuthMode.KEY to "legacy"),
                    hidden = true
                ),
                Case(
                    SecretKeys.VoiceInputAsrAppKey.KEY,
                    mapOf(provider to "doubao"),
                    "豆包鉴权方式",
                    null,
                    hidden = true
                ),
                Case(
                    "voice_input.polish_token_groq",
                    mapOf(SettingKeys.VoiceInputPolishProvider.KEY to "groq"),
                    "文本润色",
                    mapOf(on(SettingKeys.VoiceInputPolishText.KEY), SettingKeys.VoiceInputPolishProvider.KEY to "groq"),
                    hidden = true
                ),
                Case(language, emptyMap(), "自动判断语言", mapOf(provider to "openai")),
                Case(language, mapOf(provider to "siliconflow"), "自动判断语言", mapOf(provider to "groq")),
                Case(language, mapOf(provider to "doubao"), "自动判断语言", mapOf(provider to "zhipu")),
                Case(
                    language,
                    mapOf(SettingKeys.VoiceInputLocalAsrModel.KEY to "x-asr-zh-en-offline"),
                    "自动判断语言",
                    mapOf(provider to "custom")
                ),
                Case(SettingKeys.VoiceInputAsrModel.KEY, emptyMap(), "整段上传", mapOf(provider to "openai")),
                Case(
                    SettingKeys.VoiceInputAsrModel.KEY,
                    mapOf(provider to "doubao"),
                    "整段上传",
                    mapOf(provider to "minimax")
                ),
                Case(
                    SettingKeys.VoiceInputPolishThinking.KEY,
                    mapOf(polishing, polish to "https://deepseek.com.example.org/v1"),
                    "DeepSeek",
                    mapOf(polishing, polish to "https://api.deepseek.com/v1")
                ),
                Case(preedit, emptyMap(), "双拼", mapOf(scheme to SHUANGPIN), hidden = true),
                Case(inlinePreedit, emptyMap(), "双拼", mapOf(scheme to SHUANGPIN), hidden = true),
                Case(SettingKeys.UtilityJianpinMode.KEY, emptyMap(), "双拼", mapOf(scheme to SHUANGPIN)),
                Case(SettingKeys.KeybindingsCommitPinyinShiftEnter.KEY, emptyMap(), "双拼", mapOf(scheme to SHUANGPIN)),
                Case(SettingKeys.AssociationSentenceNeuralKeyboard.KEY, emptyMap(), "词典与模型", null),
                Case(SettingKeys.AssociationContextCandidateRerank.KEY, emptyMap(), "词典与模型", null),
                Case(slash, emptyMap(), "双拼直接辅助码", mapOf(on(direct), on(uppercase))),
                Case(slash, mapOf(on(direct)), "至少留一个", mapOf(on(direct), on(uppercase))),
                Case(uppercase, mapOf(on(direct), off(slash), on(uppercase)), "至少留一个", mapOf(on(direct))),
                Case(
                    SettingKeys.HelpcodeShuangpinDirectHelpcodeEndTrigger.KEY,
                    emptyMap(),
                    "双拼直接辅助码",
                    mapOf(on(direct))
                ),
                Case(
                    SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon.KEY,
                    s2,
                    "至少留一个",
                    s2 + on(SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY)
                ),
                Case(
                    SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY,
                    mapOf(on(direct)),
                    "直接辅助码尾部触发",
                    mapOf(on(direct), on(SettingKeys.HelpcodeShuangpinDirectHelpcodeEndTrigger.KEY))
                ),
                Case(
                    SettingKeys.InputEnumerationCommaBackslash.KEY,
                    mapOf(off(SettingKeys.InputEnumerationCommaSlash.KEY)),
                    "至少留一个",
                    emptyMap()
                ),
                Case(
                    SettingKeys.InputEnumerationCommaSlash.KEY,
                    mapOf(off(SettingKeys.InputEnumerationCommaBackslash.KEY)),
                    "至少留一个",
                    emptyMap()
                ),
                Case(SettingKeys.UtilityDateTimeMenu.KEY, mapOf(off(datesMixed)), "日期时间混入候选", emptyMap()),
                Case(SettingKeys.InputChineseAsciiSpacingWithinWord.KEY, emptyMap(), "中英文间自动加空格", mapOf(on(spacing))),
                Case(
                    SettingKeys.AndroidChinesePunctuation.KEY,
                    mapOf(SettingKeys.InputPunctuationLock.KEY to "english"),
                    "标点锁定",
                    emptyMap()
                ),
                Case(SettingKeys.InputQuanpinQuoteSelectsThird.KEY, emptyMap(), "分号与单引号选二三候选", mapOf(on(quoting))),
                Case(
                    SettingKeys.FrequencyAdjustmentTriggerCount.KEY,
                    mapOf(
                        SettingKeys.FrequencyAdjustmentMode.KEY to 0,
                        SettingKeys.FrequencyAdjustmentJapaneseMode.KEY to 0
                    ),
                    "关闭",
                    mapOf(
                        SettingKeys.FrequencyAdjustmentMode.KEY to 0,
                        SettingKeys.FrequencyAdjustmentJapaneseMode.KEY to 1
                    )
                ),
                Case(
                    SettingKeys.FrequencyAdjustmentLinearStep.KEY,
                    emptyMap(),
                    "线性",
                    mapOf(SettingKeys.FrequencyAdjustmentJapaneseMode.KEY to LINEAR),
                    hidden = true
                ),
                Case(
                    SettingKeys.GeneralCandidateTranslationPhonetics.KEY,
                    emptyMap(),
                    "中文候选译文",
                    mapOf(on(translations))
                ),
                Case(
                    SettingKeys.GeneralCandidateTranslationPhonetics.KEY,
                    mapOf(on(translations), SettingKeys.TencentTmtTargetLanguage.KEY to "fr"),
                    "英语",
                    mapOf(on(translations))
                )
            )
    }

    private fun switchedOn(translations: String): List<Case> {
        val english = SettingKeys.GeneralEnglishCandidateTranslations.KEY
        val assistant = SettingKeys.AiAssistantEnabled.KEY
        val smart = SettingKeys.InputSmartPunctuation.KEY
        val polish = SettingKeys.VoiceInputPolishText.KEY
        return listOf(
            Triple(SettingKeys.TranslationProvider.KEY, translations, "中文候选译文"),
            Triple(SettingKeys.GeneralCandidateTranslationShowPos.KEY, translations, "中文候选译文"),
            Triple(SettingKeys.GeneralCandidateTranslationSingleSense.KEY, translations, "中文候选译文"),
            Triple(SettingKeys.TranslationEnglishProvider.KEY, english, "英文候选释义"),
            Triple(SettingKeys.GeneralEnglishCandidateTranslationShowPos.KEY, english, "英文候选释义"),
            Triple(SettingKeys.GeneralEnglishCandidateTranslationSingleSense.KEY, english, "英文候选释义"),
            Triple(SettingKeys.AiAssistantCandidatePosition.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.AiAssistantPromptId.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.AiAssistantCandidateLimit.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.AiAssistantThinking.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.AiAssistantPromptCustom1.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.AiAssistantJsonMode.KEY, assistant, "AI 联想"),
            Triple(SettingKeys.InputSmartPunctuationSpaceConvert.KEY, smart, "智能标点"),
            Triple(SettingKeys.InputSmartPunctuationRepeatToChinese.KEY, smart, "智能标点"),
            Triple(SettingKeys.InputSmartPunctuationDirectDigit.KEY, smart, "智能标点"),
            Triple(SettingKeys.InputSmartPunctuationDirectLetter.KEY, smart, "智能标点"),
            Triple(SettingKeys.InputWordToCharacterKeys.KEY, SettingKeys.InputWordToCharacter.KEY, "以词定字"),
            Triple(SettingKeys.VoiceInputPolishProvider.KEY, polish, "文本润色"),
            Triple(SettingKeys.VoiceInputPolishPromptId.KEY, polish, "文本润色"),
            Triple(SettingKeys.VoiceInputPolishEndpoint.KEY, polish, "文本润色"),
            Triple(SettingKeys.VoiceInputPolishModel.KEY, polish, "文本润色")
        ).map { (key, switch, said) -> Case(key, mapOf(off(switch)), said, mapOf(on(switch))) } + listOf(
            Case(
                SettingKeys.AiAssistantJsonMode.KEY,
                mapOf(off(assistant)),
                "AI 服务",
                mapOf(SettingKeys.TranslationProvider.KEY to "ai")
            ),
            Case(
                SettingKeys.AiAssistantPromptCustom2.KEY,
                mapOf(on(assistant)),
                "AI 提示词槽位",
                mapOf(on(assistant), SettingKeys.AiAssistantPromptId.KEY to "custom_2"),
                hidden = true
            ),
            Case(
                SettingKeys.VoiceInputPolishPromptCustom3.KEY,
                mapOf(on(polish)),
                "选这个位置",
                mapOf(on(polish), SettingKeys.VoiceInputPolishPromptId.KEY to "custom_3"),
                hidden = true
            )
        )
    }

    private fun chosenServices(recognizer: String): List<Case> {
        val chinese = SettingKeys.TranslationProvider.KEY
        val english = SettingKeys.TranslationEnglishProvider.KEY
        val translated = listOf(
            SettingKeys.TencentTmtRegion.KEY to "tencent",
            SecretKeys.TencentTmtSecretId.KEY to "tencent",
            SecretKeys.TencentTmtSecretKey.KEY to "tencent",
            SettingKeys.BilibiliTranslateModel.KEY to "bilibili",
            SecretKeys.AliyunMtSecretId.KEY to "aliyun",
            SecretKeys.AliyunMtSecretKey.KEY to "aliyun",
            SecretKeys.NiutransAppId.KEY to "niutrans",
            SecretKeys.NiutransApikey.KEY to "niutrans",
            SettingKeys.CustomTranslationEndpoint.KEY to "custom",
            SecretKeys.CustomTranslationApiKey.KEY to "custom"
        ).flatMap { (key, service) ->
            listOf(chinese, english).map {
                Case(key, mapOf(chinese to "ai"), "在线翻译服务", mapOf(it to service), hidden = true)
            }
        }
        val doubao = listOf(
            SettingKeys.VoiceInputDoubaoAuthMode.KEY,
            SettingKeys.VoiceInputAsrResourceId.KEY,
            SettingKeys.VoiceInputDoubaoEnableNonstream.KEY,
            SettingKeys.VoiceInputDoubaoEnableItn.KEY,
            SettingKeys.VoiceInputDoubaoEnablePunc.KEY,
            SettingKeys.VoiceInputDoubaoEnableDdc.KEY,
            SettingKeys.VoiceInputDoubaoBoostingTableId.KEY
        ).map { Case(it, mapOf(recognizer to "groq"), "识别服务商", mapOf(recognizer to "doubao"), hidden = true) }
        return translated + doubao + listOf(
            Case(
                SettingKeys.VoiceInputAsrEndpoint.KEY,
                emptyMap(),
                "云端",
                mapOf(recognizer to "groq"),
                hidden = true
            ),
            Case(
                SettingKeys.VoiceInputLocalAsrModel.KEY,
                mapOf(recognizer to "groq"),
                "本地离线",
                emptyMap(),
                hidden = true
            )
        )
    }

    private fun arrange(values: Map<String, Any>) {
        val preferences = SettingsStore(app).raw()
        val editor = preferences.edit().clear()
        SkinChoice.of(app).choose(false, Look.Theme("auto"))
        SkinChoice.of(app).choose(true, null)
        for ((key, value) in values) {
            if (key == skin.first) continue
            val storage = entries.getValue(key).storage
            when (value) {
                is Boolean -> editor.putBoolean(storage, value)
                is Int -> editor.putInt(storage, value)
                else -> editor.putString(storage, value as String)
            }
        }
        editor.commit()
        if (skin.first in values) {
            val design = SkinDesign(keyBackground = 0xFF0000)
            val id = checkNotNull(SkinLibrary.of(app).save("测试", design))
            SkinChoice.of(app).choose(false, Look.Design(id, design))
            SkinChoice.of(app).choose(true, Look.Design(id, design))
        }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun screen(page: String?, anchor: String? = null): ActivityController<SettingsActivity> {
        val intent = Intent(app, SettingsActivity::class.java)
        if (page != null) intent.putExtra(SettingsActivity.EXTRA_PAGE, page)
        if (anchor != null) intent.putExtra(SettingsActivity.EXTRA_ANCHOR, anchor)
        return Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().also { idle() }
    }

    private fun page(key: String) = screen(entries.getValue(key).page!!.name)

    private fun ActivityController<SettingsActivity>.root(): View = get().window.decorView

    private fun tree(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(tree(view.getChildAt(i)))
    }

    private class Row(val holder: ViewGroup) {
        val control: View get() = holder.getChildAt(0)
        val reason: TextView get() = holder.getChildAt(1) as TextView
        val said: String get() = if (reason.visibility == View.VISIBLE) reason.text.toString() else ""
    }

    private fun ActivityController<SettingsActivity>.row(key: String) =
        Row(checkNotNull(root().findViewWithTag<ViewGroup>(key)) { key })

    private fun Row.toggle(): CompoundButton = tree(control).filterIsInstance<CompoundButton>().first()

    private fun Row.tap() {
        control.performClick()
        idle()
    }

    private fun built(host: SettingsActivity, key: String, revealed: String? = null): Row {
        val rows = SettingRows(host, TraditionalDisplay(host), emptyMap(), {}, {}, revealed = revealed)
        return Row(rows.add(LinearLayout(host), entries.getValue(key)) as ViewGroup)
    }

    @Test
    fun everySurveyedSettingFollowsItsPrerequisite() {
        val host = screen(null).get()
        val failures = mutableListOf<String>()
        for ((index, case) in cases().withIndex()) {
            fun check(passed: Boolean, what: String) {
                if (!passed) failures.add("#$index ${case.key}: $what")
            }
            arrange(case.unmet)
            val before = SettingsStore(app).raw().all.toMap()
            val unmet = built(host, case.key)
            if (case.hidden) {
                check(unmet.holder.visibility == View.GONE, "shown while it should be hidden")
                val reached = built(host, case.key, revealed = case.key)
                check(reached.holder.visibility == View.VISIBLE, "hidden when reached from search")
                check(!reached.control.isEnabled, "usable when reached from search")
                check(case.said in reached.said, "said '${reached.said}' when reached")
            } else {
                check(unmet.holder.visibility == View.VISIBLE, "hidden")
                check(!unmet.control.isEnabled, "still usable")
                check(case.said in unmet.said, "said '${unmet.said}'")
            }
            check(before == SettingsStore(app).raw().all.toMap(), "showing the row wrote a value")
            val met = case.met ?: continue
            arrange(met)
            val ready = built(host, case.key)
            val usable = ready.holder.visibility == View.VISIBLE && ready.control.isEnabled
            check(usable, "unusable when met: ${ready.said}")
        }

        assertEquals("", failures.joinToString("\n"))
    }

    @Test
    fun whateverIsUnavailableOutOfTheBoxSaysWhyOnItsPage() {
        arrange(emptyMap())
        val prerequisites = Prerequisites(app)
        val facts = Prerequisites.factsOf(app)
        var explained = 0
        for (page in SettingPage.entries) {
            val screen = screen(page.name)
            for (entry in SettingCatalog.entries.filter { it.page == page }) {
                val state = prerequisites.of(entry)
                val unmet = SettingNeeds.of(entry.key).any { !it.met(facts) }
                assertEquals(entry.key, unmet, state.message.isNotEmpty())
                if (!unmet) continue
                val row = screen.row(entry.key)
                if (state.hidden) {
                    assertEquals(entry.key, View.GONE, row.holder.visibility)
                } else {
                    assertEquals(entry.key, state.message, row.said)
                }
                explained++
            }
            screen.pause().stop().destroy()
        }

        assertTrue(explained > 20)
        val unshown = SettingCatalog.entries.filter { it.page == null && SettingNeeds.of(it.key).isNotEmpty() }
        assertEquals(emptyList<String>(), unshown.map { it.key })
    }

    private val shaped = listOf(
        SettingKeys.AndroidKeyRadius.KEY,
        SettingKeys.AndroidKeyBorder.KEY,
        SettingKeys.AppearanceFirstCandidateBackground.KEY
    )

    private fun skinOnTheLightSideOnly() {
        arrange(emptyMap())
        val design = SkinDesign(keyBackground = 0xFF0000)
        val id = checkNotNull(SkinLibrary.of(app).save("测试", design))
        SkinChoice.of(app).choose(false, Look.Design(id, design))
    }

    private fun assertUsableForTheBuiltInSide() {
        val host = screen(null).get()
        for (key in shaped) {
            val row = built(host, key)
            assertTrue("$key ${row.said}", row.control.isEnabled)
            assertTrue("$key ${row.said}", "只对用内置主题的那一侧起作用" in row.said)
        }
    }

    @Test
    fun aSkinOnTheSideInViewLeavesTheOtherSidesShapeEditable() {
        skinOnTheLightSideOnly()

        assertUsableForTheBuiltInSide()
    }

    @Test
    @Config(qualifiers = "zh-rCN-night")
    fun lightSettingsPagesByNightDoNotDecideForTheDarkKeyboard() {
        skinOnTheLightSideOnly()
        SettingsStore(app).setString(SettingKeys.AppearanceThemeSettings.STORAGE, "light")

        assertUsableForTheBuiltInSide()
    }

    @After
    fun forgetTheResourceStore() {
        Class.forName("app.msime.android.resources.AppResourcesKt").getDeclaredField("shared")
            .apply { isAccessible = true }.set(null, null)
    }

    private fun ActivityController<SettingsActivity>.answerConsent(button: Int) {
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(button).performClick()
        idle()
        laidOut(400)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h400dp-mdpi")
    fun theRowThatAskedForConsentStaysPutWhenTheAnswerIsGiven() {
        for (button in listOf(DialogInterface.BUTTON_POSITIVE, DialogInterface.BUTTON_NEGATIVE)) {
            arrange(emptyMap())
            app.dataDir.resolve("shared_prefs").listFiles().orEmpty().forEach {
                app.getSharedPreferences(it.nameWithoutExtension, Context.MODE_PRIVATE).edit().clear().commit()
            }
            val key = SettingKeys.GeneralCloudCandidates.KEY
            val screen = page(key)
            screen.laidOut(400)
            val row = screen.row(key)
            val scroll = generateSequence(row.holder.parent) { it.parent }.filterIsInstance<ScrollView>().first()
            val within = Rect().also { scroll.offsetDescendantRectToMyCoords(row.holder, it) }.top
            scroll.scrollTo(0, within - 100)
            val start = row.holder.topInWindow()

            row.tap()
            screen.laidOut(400)
            assertEquals("asking", start, row.holder.topInWindow())
            screen.answerConsent(button)

            assertEquals("answered $button", start, row.holder.topInWindow())
        }
    }

    @Test
    fun aModelOnDiskMakesTheNeuralSwitchUsable() {
        arrange(emptyMap())
        forgetTheResourceStore()
        val prerequisites = Prerequisites(app)
        val entry = entries.getValue(SettingKeys.AssociationSentenceNeuralKeyboard.KEY)
        assertTrue(prerequisites.of(entry).blocked)
        val folder = File(app.noBackupFilesDir, "resources/$NEURAL_MODEL")
        File(folder, "v1").mkdirs()
        File(folder, "v1/$NEURAL_MODEL_FILE").writeText("model")
        File(folder, "current").writeText("v1\nrerank-v2\n")
        assertFalse(prerequisites.of(entry).blocked)

        val row = page(SettingKeys.AssociationSentenceNeuralKeyboard.KEY)
            .row(SettingKeys.AssociationSentenceNeuralKeyboard.KEY)

        assertTrue(row.said, row.control.isEnabled)
    }

    @Test
    fun turningOneSideOffWhenBothAreStoredOnLeavesTheOtherAlone() {
        val direct = SettingKeys.HelpcodeShuangpinDirectHelpcode
        val tail = SettingKeys.HelpcodeShuangpinHelpcode
        for ((tapped, kept) in listOf(direct.KEY to tail.STORAGE, tail.KEY to direct.STORAGE)) {
            arrange(mapOf(on(direct.KEY), on(tail.KEY)))
            val screen = page(tapped)

            screen.row(tapped).tap()

            assertFalse(screen.row(tapped).toggle().isChecked)
            assertTrue(tapped, SettingsStore(app).getBool(kept, false))
        }
    }

    private fun ActivityController<SettingsActivity>.laidOut(height: Int = 800) {
        val root = root()
        root.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 411, height)
        root.viewTreeObserver.dispatchOnPreDraw()
    }

    private fun View.topInWindow(): Int = IntArray(2).also(::getLocationInWindow)[1]

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
    fun theTappedRowStaysUnderTheFingerWhileReasonsAboveItComeAndGo() {
        arrange(emptyMap())
        for (key in listOf(
            SettingKeys.HelpcodeShuangpinDirectHelpcode.KEY,
            SettingKeys.HelpcodeShuangpinHelpcode.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcode.KEY
        )) {
            arrange(emptyMap())
            val screen = page(key)
            screen.laidOut()
            val row = screen.row(key)
            val scroll = generateSequence(row.holder.parent) { it.parent }.filterIsInstance<ScrollView>().first()
            val within = Rect().also { scroll.offsetDescendantRectToMyCoords(row.holder, it) }.top
            scroll.scrollTo(0, within - 300)
            val start = row.holder.topInWindow()
            repeat(2) {
                row.tap()
                screen.laidOut()
                assertEquals(key, start, row.holder.topInWindow())
            }
        }
    }

    @Test
    fun changingThePrerequisiteOnTheSamePageTakesEffectAtOnceAndKeepsTheStoredValue() {
        val border = SettingKeys.AndroidKeyBorder
        val stroke = SettingKeys.AndroidKeyBorderStroke
        arrange(mapOf(on(stroke.KEY), off(border.KEY)))
        val screen = page(border.KEY)
        assertFalse(screen.row(stroke.KEY).toggle().isEnabled)
        assertTrue(screen.row(stroke.KEY).toggle().isChecked)

        screen.row(border.KEY).tap()
        assertTrue(screen.row(stroke.KEY).control.isEnabled)
        assertEquals("", screen.row(stroke.KEY).said)

        screen.row(border.KEY).tap()
        screen.row(stroke.KEY).tap()

        assertFalse(screen.row(stroke.KEY).control.isEnabled)
        assertTrue(screen.row(stroke.KEY).toggle().isChecked)
        assertTrue(SettingsStore(app).getBool(stroke.STORAGE, false))
    }

    @Test
    fun aScreenReaderHearsThatTheRowIsUnavailableAndWhy() {
        val stroke = SettingKeys.AndroidKeyBorderStroke.KEY
        arrange(mapOf(off(SettingKeys.AndroidKeyBorder.KEY)))
        val screen = page(stroke)
        val row = screen.row(stroke)
        for (target in listOf(row.control, row.toggle())) {
            assertFalse(target.isEnabled)
            val heard = target.contentDescription.toString()
            assertTrue(heard, "按键描边" in heard && "不可用" in heard && row.said in heard)
        }

        screen.row(SettingKeys.AndroidKeyBorder.KEY).tap()

        assertNull(row.control.contentDescription)
        assertEquals("按键描边", row.toggle().contentDescription.toString())
    }

    @Test
    fun switchingOneSideOfTheHelpcodeSchemesOnSwitchesTheOtherOff() {
        val direct = SettingKeys.HelpcodeShuangpinDirectHelpcode
        val tail = SettingKeys.HelpcodeShuangpinHelpcode
        val mid = SettingKeys.HelpcodeShuangpinMidSentenceHelpcode
        arrange(mapOf(on(tail.KEY), on(mid.KEY)))
        val screen = page(direct.KEY)
        val store = SettingsStore(app)
        fun stored() = listOf(
            store.getBool(direct.STORAGE, direct.DEFAULT),
            store.getBool(tail.STORAGE, tail.DEFAULT),
            store.getBool(mid.STORAGE, mid.DEFAULT)
        )
        fun shown() = listOf(direct.KEY, tail.KEY, mid.KEY).map { screen.row(it).toggle().isChecked }
        assertTrue(screen.row(direct.KEY).said, "打开本项会关掉" in screen.row(direct.KEY).said)

        screen.row(direct.KEY).tap()
        assertEquals(listOf(true, false, false), stored())
        assertEquals(listOf(true, false, false), shown())
        assertTrue(screen.row(tail.KEY).said, "打开本项会关掉" in screen.row(tail.KEY).said)

        screen.row(tail.KEY).tap()
        assertEquals(listOf(false, true, false), stored())
        assertEquals(listOf(false, true, false), shown())

        screen.row(direct.KEY).tap()
        screen.row(mid.KEY).tap()
        assertEquals(listOf(false, false, true), stored())
        assertEquals(listOf(false, false, true), shown())
    }

    @Test
    fun aStoredStateWithBothSidesOnSaysWhichOneIsIdle() {
        val tail = SettingKeys.HelpcodeShuangpinHelpcode.KEY
        arrange(mapOf(on(tail), on(SettingKeys.HelpcodeShuangpinDirectHelpcode.KEY)))
        val row = page(tail).row(tail)

        assertTrue(row.control.isEnabled)
        assertTrue(row.said, "现在不起作用" in row.said)
    }

    @Test
    fun aStoredStateWithEveryKeyOffSaysWhatStillWorks() {
        val semicolon = SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon.KEY
        val backslash = SettingKeys.InputEnumerationCommaBackslash.KEY
        arrange(
            mapOf(
                on(SettingKeys.HelpcodeShuangpinHelpcode.KEY),
                off(SettingKeys.HelpcodeShuangpinHelpcodeDirect.KEY),
                off(semicolon),
                off(backslash),
                off(SettingKeys.InputEnumerationCommaSlash.KEY)
            )
        )
        val row = page(semicolon).row(semicolon)

        assertTrue(row.control.isEnabled)
        assertTrue(row.said, "仍按分号引导" in row.said)
        assertTrue(page(backslash).row(backslash).said.contains("按反斜杠"))
    }

    @Test
    fun theDoubaoAppKeyShowsWheneverItIsWhatSignsIn() {
        val key = SecretKeys.VoiceInputAsrAppKey.KEY
        val mode = SettingKeys.VoiceInputDoubaoAuthMode
        fun signsIn(stored: String?, kept: Boolean): Boolean {
            val store = SettingsStore(app)
            store.raw().edit().clear().commit()
            store.setString(SettingKeys.VoiceInputAsrProvider.STORAGE, "doubao")
            stored?.let { store.setString(mode.STORAGE, it) }
            val facts = SettingFacts(store, { listOf(false, false) }, { false }, { true }, { kept })
            return SettingNeeds.of(key).all { it.met(facts) }
        }

        assertTrue(signsIn(null, kept = true))
        assertFalse(signsIn(null, kept = false))
        assertTrue(signsIn("legacy", kept = false))
        assertFalse(signsIn("api_key", kept = true))
    }

    private fun choices(screen: ActivityController<SettingsActivity>, key: String): ListView {
        screen.row(key).let { row -> tree(row.control).first { it.hasOnClickListeners() }.performClick() }
        idle()
        return (ShadowDialog.getLatestDialog() as AlertDialog).listView
    }

    private fun ListView.usable() = (0 until adapter.count).filter { adapter.isEnabled(it) }

    @Test
    fun theKeysThatTurnPagesCannotBeChosenForPickingACharacter() {
        val keys = SettingKeys.InputWordToCharacterKeys
        arrange(emptyMap())
        val screen = page(keys.KEY)
        assertTrue(screen.row(keys.KEY).said, "减号和等号现在是翻页键" in screen.row(keys.KEY).said)
        val list = choices(screen, keys.KEY)
        assertEquals(listOf(0), list.usable())
        shadowOf(list).performItemClick(1)
        idle()
        assertFalse(SettingsStore(app).raw().contains(keys.STORAGE))

        screen.row(SettingKeys.GeneralPagingMinusEqual.KEY).tap()

        assertEquals("", screen.row(keys.KEY).said)
        shadowOf(choices(screen, keys.KEY)).performItemClick(1)
        idle()
        assertEquals("minus_equal", SettingsStore(app).getString(keys.STORAGE, null))
    }

    @Test
    fun withoutAnOnlineServiceOnlyTheDefaultTargetLanguageCanBeChosen() {
        val targets = listOf(
            Triple(
                SettingKeys.TencentTmtTargetLanguage.KEY,
                SettingKeys.TranslationProvider.KEY,
                SettingKeys.GeneralCandidateTranslations.KEY
            ),
            Triple(
                SettingKeys.TranslationEnglishTargetLanguage.KEY,
                SettingKeys.TranslationEnglishProvider.KEY,
                SettingKeys.GeneralEnglishCandidateTranslations.KEY
            )
        )
        for ((target, provider, switch) in targets) {
            arrange(mapOf(on(switch)))
            val screen = page(target)
            assertTrue(screen.row(target).said, "在线翻译服务" in screen.row(target).said)
            assertEquals(listOf(0), choices(screen, target).usable())

            arrange(mapOf(on(switch), provider to "bilibili"))
            val online = page(target)

            assertEquals("", online.row(target).said)
            assertEquals(10, choices(online, target).usable().size)
        }
    }

    @Test
    fun aSearchResultSaysWhyItsSettingIsUnavailable() {
        arrange(emptyMap())
        val screen = screen(null)
        fun results(query: String): List<View> {
            screen.get().findViewById<EditText>(R.id.settings_search).setText(query)
            idle()
            return tree(screen.root()).filter { it.hasOnClickListeners() }.toList()
        }
        val step = results("线性步长").first { "线性步长" in "${it.contentDescription}" }
        assertTrue("${step.contentDescription}", "不可用" in "${step.contentDescription}")
        assertTrue(tree(step).filterIsInstance<TextView>().any { "线性" in it.text && "可用" in it.text })

        step.performClick()

        val opened = shadowOf(screen.get()).nextStartedActivity
        val anchor = opened.getStringExtra(SettingsActivity.EXTRA_ANCHOR)
        assertEquals(SettingKeys.FrequencyAdjustmentLinearStep.KEY, anchor)
    }

    @Test
    fun aSearchResultStopsSayingUnavailableOnceTheUserComesBack() {
        arrange(mapOf(off(SettingKeys.AndroidKeyBorder.KEY)))
        val screen = screen(null)
        screen.get().findViewById<EditText>(R.id.settings_search).setText("按键描边")
        idle()
        fun heard() = tree(screen.root()).map { "${it.contentDescription}" }.filter { "按键描边" in it }.toList()
        assertEquals(1, heard().count { "不可用" in it })
        SettingsStore(app).setBool(SettingKeys.AndroidKeyBorder.STORAGE, true)

        screen.pause().resume()
        idle()

        assertEquals(0, heard().count { "不可用" in it })
    }

    @Test
    fun comingBackToThePageShowsWhatChangedElsewhere() {
        val language = SettingKeys.VoiceInputLanguage.KEY
        arrange(emptyMap())
        val screen = page(language)
        assertFalse(screen.row(language).control.isEnabled)
        SettingsStore(app).setString(SettingKeys.VoiceInputAsrProvider.STORAGE, "openai")

        screen.pause().resume()
        idle()

        assertTrue(screen.row(language).control.isEnabled)
    }
}
