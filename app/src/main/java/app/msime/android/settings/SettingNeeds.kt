/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

import android.content.Context
import app.msime.android.R

interface SettingAsset {
    val name: String

    fun installed(context: Context): Boolean
}

const val NEURAL_MODEL_ASSET = "neural-model"
const val WUBI_TABLE_ASSET = "wubi-table"

class SettingFacts(
    private val store: SettingsStore,
    private val customSkins: () -> List<Boolean>,
    private val deepSeek: (String) -> Boolean,
    private val asset: (String) -> Boolean,
    private val secretKept: (String) -> Boolean
) {
    private val voice = VoiceSettings(store)

    val customSkinOnEverySide: Boolean get() = customSkins().all { it }

    val customSkinOnOneSide: Boolean get() = customSkins().distinct().size > 1

    val recognizer: AsrProvider get() = voice.asrProvider

    val localModel: String get() = voice.localModel

    val polisher: PolishProvider get() = voice.polishProvider

    val polishesWithDeepSeek: Boolean get() = deepSeek(voice.polishEndpoint)

    fun on(setting: BooleanSetting): Boolean = store.read(setting)

    fun number(setting: IntSetting): Int = store.read(setting)

    fun chosen(setting: ChoiceSetting): String = store.choose(setting)

    val signsInToDoubaoWithAppId: Boolean
        get() = when (val mode = voice.doubaoAuthMode) {
            null -> secretKept(SecretKeys.VoiceInputAsrAppKey.KEY)
            else -> mode == SettingKeys.VoiceInputDoubaoAuthMode.VALUES[1]
        }

    fun installed(name: String): Boolean = asset(name)
}

enum class Effect { BLOCK, HIDE, NOTE }

class Need(
    val reason: Int,
    val about: List<String> = emptyList(),
    val effect: Effect = Effect.BLOCK,
    val options: Set<Any> = emptySet(),
    val keepsOne: Boolean = false,
    val met: SettingFacts.() -> Boolean
)

object SettingNeeds {
    private val direct = SettingKeys.HelpcodeShuangpinDirectHelpcode
    private val directSlash = SettingKeys.HelpcodeShuangpinDirectHelpcodeSlash
    private val directUppercase = SettingKeys.HelpcodeShuangpinDirectHelpcodeUppercase
    private val endTrigger = SettingKeys.HelpcodeShuangpinDirectHelpcodeEndTrigger
    private val tail = SettingKeys.HelpcodeShuangpinHelpcode
    private val attached = SettingKeys.HelpcodeShuangpinHelpcodeDirect
    private val tailBacktick = SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick
    private val tailSemicolon = SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon
    private val tailUppercase = SettingKeys.HelpcodeShuangpinHelpcodeTriggerUppercase
    private val mid = SettingKeys.HelpcodeShuangpinMidSentenceHelpcode
    private val slashMark = SettingKeys.InputEnumerationCommaSlash
    private val backslashMark = SettingKeys.InputEnumerationCommaBackslash

    private val exclusive: Map<String, List<String>> = mapOf(
        direct.KEY to listOf(tail.KEY, mid.KEY),
        tail.KEY to listOf(direct.KEY),
        mid.KEY to listOf(direct.KEY)
    )

    fun turnsOff(key: String): List<String> = exclusive[key].orEmpty()

    fun of(key: String): List<Need> = needs[key].orEmpty()

    private val needs: Map<String, List<Need>> by lazy {
        appearance() + input() + helpcode() + paging() + candidates() + services() + voiceKeys() +
            translationKeys() + aiAssistant()
    }

    private fun appearance(): Map<String, List<Need>> {
        val skin = listOf(
            Need(R.string.need_built_in_theme) { !customSkinOnEverySide },
            Need(R.string.note_skin_one_side, effect = Effect.NOTE) { !customSkinOnOneSide }
        )
        val shuangpin = scheme(ChineseScheme.SHUANGPIN, R.string.need_scheme_shuangpin, Effect.HIDE)
        val vibrating = Need(R.string.need_haptics, listOf(SettingKeys.AndroidHapticMode.KEY)) {
            number(SettingKeys.AndroidHapticMode) != SettingsStore.FEEDBACK_DISABLED
        }
        return mapOf(
            SettingKeys.AndroidVibrateMs.KEY to listOf(vibrating),
            SettingKeys.AndroidVibrateLongMs.KEY to listOf(vibrating),
            SettingKeys.AndroidKeyBorder.KEY to skin,
            SettingKeys.AndroidKeyBorderStroke.KEY to skin + turnedOn(SettingKeys.AndroidKeyBorder),
            SettingKeys.AndroidKeyRadius.KEY to skin,
            SettingKeys.AndroidShiftCornerHint.KEY to listOf(turnedOn(SettingKeys.AndroidKeyCornerHints)),
            SettingKeys.AppearanceFirstCandidateBackground.KEY to skin,
            SettingKeys.AndroidVibrateAmplitude.KEY to listOf(
                vibrating,
                Need(
                    R.string.need_vibration_duration,
                    listOf(SettingKeys.AndroidVibrateMs.KEY, SettingKeys.AndroidVibrateLongMs.KEY)
                ) {
                    number(SettingKeys.AndroidVibrateMs) > 0 || number(SettingKeys.AndroidVibrateLongMs) > 0
                }
            ),
            SettingKeys.AppearanceCandidateWindowPreeditShuangpinQuanpin.KEY to listOf(shuangpin),
            SettingKeys.AppearanceTsfPreeditShuangpinQuanpin.KEY to listOf(shuangpin)
        )
    }

    private fun input(): Map<String, List<Need>> {
        val shuangpin = scheme(ChineseScheme.SHUANGPIN, R.string.need_scheme_shuangpin)
        val wubi = scheme(ChineseScheme.WUBI, R.string.need_scheme_wubi, Effect.HIDE)
        val wubiKeys = listOf(
            SettingKeys.InputWubiSchema.KEY,
            SettingKeys.InputWubiCodeHint.KEY,
            SettingKeys.InputWubiFifthCodeTopCommit.KEY,
            SettingKeys.InputWubiFourCodeAutoCommit.KEY,
            SettingKeys.InputWubiMixedPinyin.KEY,
            SettingKeys.InputWubiZMode.KEY,
            SettingKeys.FrequencyAdjustmentWubiMode.KEY
        )
        fun withPinyinMixed(reason: Int) = Need(reason, listOf(SettingKeys.InputWubiMixedPinyin.KEY)) {
            on(SettingKeys.InputWubiMixedPinyin)
        }
        val mid = SettingKeys.HelpcodeShuangpinMidSentenceHelpcode
        val shuangpinHelpcodes = listOf(tail, mid, direct)
        val shuangpinHelping = Need(R.string.need_any_helpcode, shuangpinHelpcodes.map { it.storageKey() }) {
            shuangpinHelpcodes.any { on(it) }
        }
        val smart = turnedOn(SettingKeys.InputSmartPunctuation)
        val tabled = Need(R.string.need_wubi_table, effect = Effect.NOTE) { installed(WUBI_TABLE_ASSET) }
        return wubiKeys.associateWith { listOf(wubi) } + mapOf(
            SettingKeys.InputWubiSchema.KEY to listOf(wubi, tabled),
            SettingKeys.InputWubiCodeHint.KEY to listOf(wubi, withPinyinMixed(R.string.need_on)),
            SettingKeys.InputWubiFifthCodeTopCommit.KEY to listOf(wubi, withPinyinMixed(R.string.need_wubi_mixed)),
            SettingKeys.FrequencyAdjustmentWubiMode.KEY to listOf(wubi, turnedOn(SettingKeys.AndroidLearning)),
            SettingKeys.HelpcodeShowQpHelpcodeInCandidateWindow.KEY to
                listOf(turnedOn(SettingKeys.HelpcodeQuanpinHelpcode)),
            SettingKeys.HelpcodeShowSpHelpcodeInCandidateWindow.KEY to listOf(shuangpinHelping),
            SettingKeys.UtilityJianpinMode.KEY to listOf(shuangpin),
            SettingKeys.KeybindingsCommitPinyinShiftEnter.KEY to listOf(shuangpin),
            backslashMark.KEY to listOf(
                lastMark(backslashMark, slashMark),
                Need(R.string.note_no_mark, effect = Effect.NOTE) { on(backslashMark) || on(slashMark) }
            ),
            slashMark.KEY to listOf(lastMark(slashMark, backslashMark)),
            SettingKeys.InputChineseAsciiSpacingWithinWord.KEY to
                listOf(turnedOn(SettingKeys.InputChineseAsciiSpacing)),
            SettingKeys.AndroidChinesePunctuation.KEY to listOf(
                Need(R.string.need_punctuation_follow, listOf(SettingKeys.InputPunctuationLock.KEY)) {
                    chosen(SettingKeys.InputPunctuationLock) == SettingKeys.InputPunctuationLock.DEFAULT
                }
            ),
            SettingKeys.InputSmartPunctuationSpaceConvert.KEY to listOf(smart),
            SettingKeys.InputSmartPunctuationRepeatToChinese.KEY to listOf(smart),
            SettingKeys.InputSmartPunctuationDirectDigit.KEY to listOf(smart),
            SettingKeys.InputSmartPunctuationDirectLetter.KEY to listOf(smart),
            SettingKeys.InputQuanpinQuoteSelectsThird.KEY to
                listOf(turnedOn(SettingKeys.InputSecondThirdSemicolonQuote)),
            SettingKeys.InputWordToCharacterKeys.KEY to listOf(
                turnedOn(SettingKeys.InputWordToCharacter),
                pagingTakes(SettingKeys.GeneralPagingBrackets, "brackets", R.string.need_paging_brackets),
                pagingTakes(SettingKeys.GeneralPagingMinusEqual, "minus_equal", R.string.need_paging_minus_equal)
            )
        )
    }

    private fun helpcode(): Map<String, List<Need>> {
        val noDirect = Need(R.string.need_off, listOf(direct.KEY)) { !on(direct) }
        val tailOn = turnedOn(tail)
        val notAttached = Need(R.string.need_off, listOf(attached.KEY)) { on(direct) || !on(attached) }
        val endKeyNoDirect = Need(R.string.need_off_or_end_trigger, listOf(direct.KEY, endTrigger.KEY)) {
            !on(direct) || on(endTrigger)
        }
        val endKeyTail = Need(R.string.need_on, listOf(tail.KEY)) { on(direct) || on(tail) }
        fun lastTrigger(own: BooleanSetting) = Need(R.string.need_last_trigger, keepsOne = true) {
            val others = listOf(tailBacktick, tailSemicolon, tailUppercase) - own
            on(direct) || !on(own) || others.any { on(it) }
        }
        val overridden = listOf(
            Need(R.string.note_overridden, listOf(direct.KEY), Effect.NOTE) { !on(direct) || !on(tail) },
            Need(R.string.note_turns_off, listOf(direct.KEY), Effect.NOTE) { !on(direct) || on(tail) }
        )
        val overriddenMid = listOf(
            Need(R.string.note_overridden, listOf(direct.KEY), Effect.NOTE) { !on(direct) || !on(mid) },
            Need(R.string.note_turns_off, listOf(direct.KEY), Effect.NOTE) { !on(direct) || on(mid) }
        )
        val directOn = turnedOn(direct)
        val midKeys = listOf(
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeBacktick.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeSemicolon.KEY,
            SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeUppercase.KEY
        )
        fun lastEnding(own: BooleanSetting, other: BooleanSetting) =
            Need(R.string.need_last_ending, listOf(other.storageKey()), keepsOne = true) { !on(own) || on(other) }
        return midKeys.associateWith { listOf(noDirect, turnedOn(mid)) } + mapOf(
            tail.KEY to overridden,
            mid.KEY to overriddenMid,
            direct.KEY to listOf(
                Need(R.string.note_turns_off_both, listOf(tail.KEY, mid.KEY), Effect.NOTE) {
                    on(direct) || (!on(tail) && !on(mid))
                }
            ),
            attached.KEY to listOf(noDirect, tailOn),
            tailBacktick.KEY to listOf(endKeyNoDirect, endKeyTail, notAttached, lastTrigger(tailBacktick)),
            tailSemicolon.KEY to listOf(
                endKeyNoDirect,
                endKeyTail,
                notAttached,
                lastTrigger(tailSemicolon),
                Need(R.string.note_no_trigger, effect = Effect.NOTE) {
                    on(direct) || on(tailBacktick) || on(tailSemicolon) || on(tailUppercase)
                }
            ),
            tailUppercase.KEY to listOf(noDirect, tailOn, notAttached, lastTrigger(tailUppercase)),
            directSlash.KEY to listOf(
                directOn,
                lastEnding(directSlash, directUppercase),
                Need(R.string.note_no_ending, effect = Effect.NOTE) { on(directSlash) || on(directUppercase) }
            ),
            directUppercase.KEY to listOf(directOn, lastEnding(directUppercase, directSlash)),
            endTrigger.KEY to listOf(directOn)
        )
    }

    private fun paging(): Map<String, List<Need>> {
        val helpcodes = listOf(SettingKeys.HelpcodeQuanpinHelpcode, tail, direct)
        val helping = Need(R.string.need_any_helpcode, helpcodes.map { it.storageKey() }) { helpcodes.any { on(it) } }
        return listOf(
            SettingKeys.HelpcodePagingHelpcodeMinusEqual.KEY to SettingKeys.GeneralPagingMinusEqual,
            SettingKeys.HelpcodePagingHelpcodeCommaPeriod.KEY to SettingKeys.GeneralPagingCommaPeriod,
            SettingKeys.HelpcodePagingHelpcodeBrackets.KEY to SettingKeys.GeneralPagingBrackets,
            SettingKeys.HelpcodePagingHelpcodeTab.KEY to SettingKeys.GeneralPagingTab,
            SettingKeys.HelpcodePagingHelpcodePageUpDown.KEY to SettingKeys.GeneralPagingPageUpDown
        ).associate { (key, turning) -> key to listOf(turnedOn(turning), helping) }
    }

    private fun candidates(): Map<String, List<Need>> {
        val mixing = turnedOn(SettingKeys.UtilityMixedCandidates)
        val mixed = listOf(
            SettingKeys.GeneralCnEnMixedInput.KEY,
            SettingKeys.GeneralCnEnMixedInputMinChars.KEY,
            SettingKeys.GeneralCnEnMixedInputFirstPageCount.KEY,
            SettingKeys.GeneralEmojiMixedInput.KEY,
            SettingKeys.GeneralKaomojiMixedInput.KEY,
            SettingKeys.GeneralSymbolMixedInput.KEY,
            SettingKeys.UtilityDateTimeCandidates.KEY,
            SettingKeys.UtilityQuickPhraseCandidates.KEY,
            SettingKeys.UtilityQuickPhraseFrequency.KEY,
            SettingKeys.AndroidNineKeyEnglish.KEY
        )
        val modes = listOf(
            SettingKeys.FrequencyAdjustmentMode to SettingKeys.FrequencyAdjustmentMode.VALUES,
            SettingKeys.FrequencyAdjustmentWubiMode to SettingKeys.FrequencyAdjustmentWubiMode.VALUES,
            SettingKeys.FrequencyAdjustmentJapaneseMode to SettingKeys.FrequencyAdjustmentJapaneseMode.VALUES
        )
        fun SettingFacts.frequencyModes() = modes.map { (setting, names) -> names.getOrNull(number(setting)) }
        val neural = Need(R.string.need_neural_model) { installed(NEURAL_MODEL_ASSET) }
        val learning = turnedOn(SettingKeys.AndroidLearning)
        return mixed.associateWith { listOf(mixing) } + mapOf(
            SettingKeys.UtilityDateTimeMenu.KEY to listOf(mixing, turnedOn(SettingKeys.UtilityDateTimeCandidates)),
            SettingKeys.FrequencyAdjustmentJapaneseMode.KEY to listOf(learning),
            SettingKeys.FrequencyAdjustmentTriggerCount.KEY to listOf(
                Need(R.string.need_learning_mode) { frequencyModes().any { it != "disabled" } }
            ),
            SettingKeys.FrequencyAdjustmentLinearStep.KEY to listOf(
                Need(R.string.need_linear_mode, effect = Effect.HIDE) { "linear" in frequencyModes() }
            ),
            SettingKeys.AssociationSentenceNeuralKeyboard.KEY to listOf(neural),
            SettingKeys.AssociationContextCandidateRerank.KEY to listOf(neural)
        )
    }

    private fun services(): Map<String, List<Need>> {
        val chinese = turnedOn(SettingKeys.GeneralCandidateTranslations)
        val english = turnedOn(SettingKeys.GeneralEnglishCandidateTranslations)
        val language = listOf(
            Need(R.string.need_provider_language) { !recognizer.cloud || recognizer.takesLanguage },
            Need(R.string.need_model_language) {
                recognizer.cloud || localModel == LANGUAGE_AWARE_LOCAL_MODEL
            },
            Need(R.string.note_model_language_english, effect = Effect.NOTE) { recognizer.cloud }
        )
        return mapOf(
            SettingKeys.VoiceInputLanguage.KEY to language,
            SettingKeys.VoiceInputAsrModel.KEY to listOf(
                Need(R.string.need_upload_provider, listOf(SettingKeys.VoiceInputAsrProvider.KEY)) {
                    recognizer.cloud && !recognizer.streaming
                }
            ),
            SettingKeys.VoiceInputPolishThinking.KEY to listOf(
                polishing,
                Need(R.string.need_deepseek) { polishesWithDeepSeek }
            ),
            SettingKeys.TencentTmtTargetLanguage.KEY to listOf(
                chinese,
                onlineTarget(
                    SettingKeys.TranslationProvider,
                    SettingKeys.TranslationProvider.KEY,
                    SettingKeys.TencentTmtTargetLanguage
                )
            ),
            SettingKeys.TranslationEnglishTargetLanguage.KEY to listOf(
                english,
                onlineTarget(
                    SettingKeys.TranslationEnglishProvider,
                    SettingKeys.TranslationEnglishProvider.KEY,
                    SettingKeys.TranslationEnglishTargetLanguage
                )
            ),
            SettingKeys.VoiceInputAsrEndpoint.KEY to listOf(
                Need(R.string.need_cloud_provider, listOf(SettingKeys.VoiceInputAsrProvider.KEY), Effect.HIDE) {
                    recognizer.cloud
                }
            ),
            SettingKeys.VoiceInputLocalAsrModel.KEY to listOf(
                Need(R.string.need_local_provider, listOf(SettingKeys.VoiceInputAsrProvider.KEY), Effect.HIDE) {
                    !recognizer.cloud
                }
            ),
            SettingKeys.AndroidTranslateBoxProvider.KEY to listOf(turnedOn(SettingKeys.AndroidTranslateBox)),
            SettingKeys.TranslationProvider.KEY to listOf(chinese),
            SettingKeys.GeneralCandidateTranslationShowPos.KEY to listOf(chinese),
            SettingKeys.GeneralCandidateTranslationSingleSense.KEY to listOf(chinese),
            SettingKeys.TranslationEnglishProvider.KEY to listOf(english),
            SettingKeys.GeneralEnglishCandidateTranslationShowPos.KEY to listOf(english),
            SettingKeys.GeneralEnglishCandidateTranslationSingleSense.KEY to listOf(english),
            SettingKeys.GeneralCandidateTranslationPhonetics.KEY to listOf(
                chinese,
                Need(R.string.need_english_target, listOf(SettingKeys.TencentTmtTargetLanguage.KEY)) {
                    chosen(SettingKeys.TencentTmtTargetLanguage) == "en"
                }
            )
        )
    }

    private fun voiceKeys(): Map<String, List<Need>> {
        val recognition = AsrProvider.values().mapNotNull { provider ->
            provider.tokenKey()?.let { it to listOf(recognizedBy(provider)) }
        }
        val polishing = PolishProvider.values().map { provider ->
            provider.tokenKey() to listOf(
                Need(R.string.need_on, listOf(SettingKeys.VoiceInputPolishText.KEY), Effect.HIDE) {
                    on(SettingKeys.VoiceInputPolishText)
                },
                Need(R.string.need_voice_provider, listOf(SettingKeys.VoiceInputPolishProvider.KEY), Effect.HIDE) {
                    polisher == provider
                }
            )
        }
        val doubao = listOf(
            SettingKeys.VoiceInputDoubaoAuthMode.KEY,
            SettingKeys.VoiceInputAsrResourceId.KEY,
            SettingKeys.VoiceInputDoubaoEnableNonstream.KEY,
            SettingKeys.VoiceInputDoubaoEnableItn.KEY,
            SettingKeys.VoiceInputDoubaoEnablePunc.KEY,
            SettingKeys.VoiceInputDoubaoEnableDdc.KEY,
            SettingKeys.VoiceInputDoubaoBoostingTableId.KEY
        ).map { it to listOf(recognizedBy(AsrProvider.DOUBAO)) }
        val app = SecretKeys.VoiceInputAsrAppKey.KEY to listOf(
            recognizedBy(AsrProvider.DOUBAO),
            Need(R.string.need_legacy_auth, listOf(SettingKeys.VoiceInputDoubaoAuthMode.KEY), Effect.HIDE) {
                signsInToDoubaoWithAppId
            }
        )
        val polishRows = listOf(
            SettingKeys.VoiceInputPolishProvider.KEY,
            SettingKeys.VoiceInputPolishPromptId.KEY,
            SettingKeys.VoiceInputPolishEndpoint.KEY,
            SettingKeys.VoiceInputPolishModel.KEY
        ).associateWith { listOf(this.polishing) }
        val prompts = promptSlots(
            SettingKeys.VoiceInputPolishPromptId,
            SettingKeys.VoiceInputPolishPromptId.KEY,
            listOf(
                SettingKeys.VoiceInputPolishPromptCustom1.KEY,
                SettingKeys.VoiceInputPolishPromptCustom2.KEY,
                SettingKeys.VoiceInputPolishPromptCustom3.KEY
            ),
            this.polishing
        )
        return (recognition + polishing + doubao + app).toMap() + polishRows + prompts
    }

    private val polishing by lazy { turnedOn(SettingKeys.VoiceInputPolishText) }

    private fun promptSlots(
        slot: ChoiceSetting,
        slotKey: String,
        prompts: List<String>,
        feature: Need
    ): Map<String, List<Need>> = prompts.mapIndexed { index, key ->
        key to listOf(
            feature,
            Need(R.string.need_prompt_slot, listOf(slotKey), Effect.HIDE) { chosen(slot) == "custom_${index + 1}" }
        )
    }.toMap()

    private fun translationKeys(): Map<String, List<Need>> = mapOf(
        "tencent" to listOf(
            SettingKeys.TencentTmtRegion.KEY,
            SecretKeys.TencentTmtSecretId.KEY,
            SecretKeys.TencentTmtSecretKey.KEY
        ),
        "bilibili" to listOf(SettingKeys.BilibiliTranslateModel.KEY),
        "aliyun" to listOf(SecretKeys.AliyunMtSecretId.KEY, SecretKeys.AliyunMtSecretKey.KEY),
        "niutrans" to listOf(SecretKeys.NiutransAppId.KEY, SecretKeys.NiutransApikey.KEY),
        "custom" to listOf(SettingKeys.CustomTranslationEndpoint.KEY, SecretKeys.CustomTranslationApiKey.KEY)
    ).flatMap { (provider, keys) ->
        val chosenHere = Need(
            R.string.need_translation_provider,
            listOf(SettingKeys.TranslationProvider.KEY, SettingKeys.TranslationEnglishProvider.KEY),
            Effect.HIDE
        ) {
            chosen(SettingKeys.TranslationProvider) == provider ||
                chosen(SettingKeys.TranslationEnglishProvider) == provider
        }
        keys.map { it to listOf(chosenHere) }
    }.toMap()

    private fun aiAssistant(): Map<String, List<Need>> {
        val assisting = turnedOn(SettingKeys.AiAssistantEnabled)
        val anyAi = Need(R.string.need_ai_in_use, listOf(SettingKeys.AiAssistantEnabled.KEY)) {
            on(SettingKeys.AiAssistantEnabled) ||
                chosen(SettingKeys.TranslationProvider) == "ai" ||
                chosen(SettingKeys.TranslationEnglishProvider) == "ai"
        }
        return listOf(
            SettingKeys.AiAssistantCandidatePosition.KEY,
            SettingKeys.AiAssistantPromptId.KEY,
            SettingKeys.AiAssistantCandidateLimit.KEY,
            SettingKeys.AiAssistantThinking.KEY
        ).associateWith { listOf(assisting) } + mapOf(SettingKeys.AiAssistantJsonMode.KEY to listOf(anyAi)) +
            promptSlots(
                SettingKeys.AiAssistantPromptId,
                SettingKeys.AiAssistantPromptId.KEY,
                listOf(
                    SettingKeys.AiAssistantPromptCustom1.KEY,
                    SettingKeys.AiAssistantPromptCustom2.KEY,
                    SettingKeys.AiAssistantPromptCustom3.KEY
                ),
                assisting
            )
    }

    private fun recognizedBy(provider: AsrProvider) =
        Need(R.string.need_voice_provider, listOf(SettingKeys.VoiceInputAsrProvider.KEY), Effect.HIDE) {
            recognizer == provider
        }

    private fun turnedOn(setting: BooleanSetting) = Need(R.string.need_on, listOf(setting.storageKey())) { on(setting) }

    private fun scheme(wanted: ChineseScheme, reason: Int, effect: Effect = Effect.BLOCK) =
        Need(reason, listOf(SettingKeys.InputSchema.KEY), effect) { number(SettingKeys.InputSchema) == wanted.stored }

    private fun lastMark(own: BooleanSetting, other: BooleanSetting) =
        Need(R.string.need_last_mark, listOf(other.storageKey()), keepsOne = true) { !on(own) || on(other) }

    private fun pagingTakes(paging: BooleanSetting, option: String, reason: Int) =
        Need(reason, listOf(paging.storageKey()), options = setOf(option)) { !on(paging) }

    private fun onlineTarget(provider: ChoiceSetting, providerKey: String, target: ChoiceSetting) = Need(
        R.string.need_online_translation,
        listOf(providerKey),
        options = (target.choices - target.fallback).toSet()
    ) { chosen(provider) != provider.fallback }

    private fun BooleanSetting.storageKey(): String = keys.getValue(storage)

    private val keys: Map<String, String> by lazy { SettingCatalog.entries.associate { it.storage to it.key } }
}
