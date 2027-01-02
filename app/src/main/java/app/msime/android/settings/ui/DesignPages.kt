package app.msime.android.settings.ui

import app.msime.android.R
import app.msime.android.settings.SecretKeys
import app.msime.android.settings.SettingKeys

data class DesignSection(
    val titleRes: Int?,
    val keys: List<String>,
    val extras: List<String> = emptyList(),
    val groups: List<RowGroup> = emptyList()
) {
    fun groupOf(key: String): RowGroup? = groups.firstOrNull { key in it.keys }
}

enum class DesignKind { SETTINGS, OPEN, HELP, ABOUT, FEEDBACK }

data class DesignPage(
    val id: String,
    val titleRes: Int,
    val iconRes: Int,
    val summaryRes: Int,
    val kind: DesignKind,
    val target: String = "",
    val sections: List<DesignSection> = emptyList()
)

object DesignPages {
    const val DICT_TARGET = "app.msime.android.dictionary.DictionaryActivity"
    const val STATS_TARGET = "app.msime.android.home.StatisticsActivity"
    const val SYNC_TARGET = "app.msime.android.home.SyncActivity"
    const val SKIN_TARGET = "app.msime.android.home.SkinsActivity"
    const val TOOLBAR_TARGET = "app.msime.android.home.ToolbarSettingsActivity"

    const val SHUANGPIN_LAYOUTS = "app.msime.android.home.ShuangpinLayoutsActivity"
    private const val WUBI_TABLES = "app.msime.android.home.WubiTablesActivity"
    private const val JAPANESE_DICTIONARY = "app.msime.android.home.JapaneseDictionaryEntry"
    private const val HELPCODE_TABLES = "app.msime.android.home.HelpcodeTablesActivity"
    private const val OPTIONAL_RESOURCES = "app.msime.android.home.OptionalResourcesActivity"
    private const val AI_ACCOUNT = "app.msime.android.online.AiAccountActivity"
    private const val TRANSLATION_FILE = "app.msime.android.home.TranslationFileActivity"
    private const val VIM_APPS = "app.msime.android.home.VimAppsActivity"
    private const val VOICE_CHECK = "app.msime.android.home.VoiceCheckActivity"
    private const val SWIPE_SYMBOLS = "app.msime.android.home.SwipeSymbolsActivity"
    private const val NINE_KEY_MARKS = "app.msime.android.home.NineKeyMarksActivity"
    private const val CREDENTIAL_RESET = "app.msime.android.home.CredentialResetActivity"
    private const val BACKUP = "app.msime.android.home.BackupActivity"
    private const val RELEASED_DATA = "app.msime.android.ime.ReleasedDataActivity"
    private const val PACKS = "app.msime.android.home.PacksActivity"
    private const val DIAGNOSTIC_LOG = "app.msime.android.home.DiagnosticLogActivity"
    private const val UPDATE = "app.msime.android.services.update.UpdateActivity"

    const val UPDATE_EXTRA = UPDATE

    private fun auto(keys: List<String>, extras: List<String> = emptyList()) = DesignSection(null, keys, extras)

    private fun titled(
        titleRes: Int,
        keys: List<String>,
        extras: List<String> = emptyList(),
        groups: List<RowGroup> = emptyList()
    ) = DesignSection(titleRes, keys, extras, groups)

    private fun extra(titleRes: Int, vararg extras: String) = DesignSection(titleRes, emptyList(), extras.toList())
    private val input =
        DesignPage(
            "input",
            R.string.design_page_input,
            R.drawable.ic_design_keyboard,
            R.string.design_page_input_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    auto(
                        listOf(
                            SettingKeys.InputMode.KEY,
                            SettingKeys.InputSchema.KEY,
                            SettingKeys.InputShuangpinSchema.KEY
                        ),
                        listOf(SHUANGPIN_LAYOUTS)
                    ),
                    titled(
                        R.string.design_section_wubi,
                        listOf(
                            SettingKeys.InputWubiSchema.KEY,
                            SettingKeys.InputWubiMixedPinyin.KEY,
                            SettingKeys.InputWubiCodeHint.KEY,
                            SettingKeys.InputWubiZMode.KEY,
                            SettingKeys.InputWubiFourCodeAutoCommit.KEY,
                            SettingKeys.InputWubiFifthCodeTopCommit.KEY,
                            SettingKeys.FrequencyAdjustmentWubiMode.KEY
                        ),
                        listOf(WUBI_TABLES)
                    ),
                    titled(R.string.design_section_pinyin, emptyList()),
                    titled(
                        R.string.design_section_frequency,
                        listOf(
                            SettingKeys.FrequencyAdjustmentMode.KEY,
                            SettingKeys.FrequencyAdjustmentTriggerCount.KEY,
                            SettingKeys.FrequencyAdjustmentLinearStep.KEY,
                            SettingKeys.AndroidLearning.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_candidates,
                        listOf(
                            SettingKeys.InputDiscardSpellingOnBlur.KEY,
                            SettingKeys.InputEnterLearnsEnglishWord.KEY,
                            SettingKeys.AndroidJianpin.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_space_punct,
                        listOf(
                            SettingKeys.InputChineseAsciiSpacing.KEY,
                            SettingKeys.InputChineseAsciiSpacingWithinWord.KEY,
                            SettingKeys.InputPunctuationLock.KEY,
                            SettingKeys.InputPairedPunctuation.KEY,
                            SettingKeys.AndroidChinesePunctuation.KEY,
                            SettingKeys.AndroidFullWidth.KEY,
                            SettingKeys.InputEnumerationCommaSlash.KEY,
                            SettingKeys.InputEnumerationCommaBackslash.KEY
                        ),
                        groups = listOf(HardwareRows.marks)
                    ),
                    titled(
                        R.string.design_section_smart_punctuation,
                        listOf(
                            SettingKeys.InputSmartPunctuation.KEY,
                            SettingKeys.InputSmartPunctuationSpaceConvert.KEY,
                            SettingKeys.InputSmartPunctuationRepeatToChinese.KEY,
                            SettingKeys.InputSmartPunctuationDirectDigit.KEY,
                            SettingKeys.InputSmartPunctuationDirectLetter.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_default_state,
                        listOf(
                            SettingKeys.InputDefaultImeMode.KEY,
                            SettingKeys.InputImeModeScope.KEY,
                            SettingKeys.InputCharacterSet.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_japanese,
                        listOf(
                            SettingKeys.InputJapaneseSchema.KEY,
                            SettingKeys.InputJapaneseEditByKana.KEY,
                            SettingKeys.InputJapaneseCandidateStyle.KEY,
                            SettingKeys.InputJapaneseInlineStyle.KEY,
                            SettingKeys.InputJapaneseDictionaryHinted.KEY,
                            SettingKeys.FrequencyAdjustmentJapaneseMode.KEY
                        ),
                        listOf(JAPANESE_DICTIONARY)
                    )
                )
        )

    private val typo =
        DesignPage(
            "typo",
            R.string.design_page_typo,
            R.drawable.ic_design_edit,
            R.string.design_page_typo_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    auto(
                        listOf(
                            SettingKeys.QuanpinAutocorrectTransposition.KEY,
                            SettingKeys.QuanpinAutocorrectNeighbor.KEY,
                            SettingKeys.QuanpinAutocorrectDeletion.KEY,
                            SettingKeys.QuanpinAutocorrectInsertion.KEY
                        )
                    ),
                    auto(listOf(SettingKeys.QuanpinAutocorrectMarker.KEY))
                )
        )

    private val fuzzy =
        DesignPage(
            "fuzzy",
            R.string.design_page_fuzzy,
            R.drawable.ic_design_tune,
            R.string.design_page_fuzzy_summary,
            DesignKind.SETTINGS,
            sections = listOf(auto(listOf(SettingKeys.AndroidFuzzyRules.KEY)))
        )

    private val helpcode = DesignPage(
        "helpcode",
        R.string.design_page_helpcode,
        R.drawable.ic_design_tag,
        R.string.design_page_helpcode_summary,
        DesignKind.SETTINGS,
        sections = listOf(
            titled(
                R.string.design_section_helpcode_shuangpin,
                listOf(
                    SettingKeys.HelpcodeShuangpinHelpcode.KEY,
                    SettingKeys.HelpcodeShuangpinHelpcodeDirect.KEY,
                    SettingKeys.HelpcodeShuangpinHelpcodeTriggerSemicolon.KEY,
                    SettingKeys.HelpcodeShuangpinHelpcodeTriggerBacktick.KEY,
                    SettingKeys.HelpcodeShuangpinHelpcodeTriggerUppercase.KEY,
                    SettingKeys.HelpcodeShuangpinMidSentenceHelpcode.KEY,
                    SettingKeys.HelpcodeShuangpinDirectHelpcode.KEY,
                    SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeBacktick.KEY,
                    SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeSemicolon.KEY,
                    SettingKeys.HelpcodeShuangpinMidSentenceHelpcodeUppercase.KEY,
                    SettingKeys.HelpcodeShuangpinDirectHelpcodeSlash.KEY,
                    SettingKeys.HelpcodeShuangpinDirectHelpcodeUppercase.KEY,
                    SettingKeys.HelpcodeShuangpinDirectHelpcodeEndTrigger.KEY,
                    SettingKeys.HelpcodeShowSpHelpcodeInCandidateWindow.KEY
                ),
                groups = HelpcodeRows.shuangpin
            ),
            titled(
                R.string.design_section_helpcode_quanpin,
                listOf(
                    SettingKeys.HelpcodeQuanpinHelpcode.KEY,
                    SettingKeys.HelpcodeShowQpHelpcodeInCandidateWindow.KEY
                )
            ),
            titled(
                R.string.design_section_helpcode_paging,
                HelpcodeRows.paging.keys,
                groups = listOf(HelpcodeRows.paging)
            ),
            extra(R.string.design_section_helpcode_custom, HELPCODE_TABLES)
        )
    )
    private val ai =
        DesignPage(
            "ai",
            R.string.design_page_ai,
            R.drawable.ic_design_wand_stars,
            R.string.design_page_ai_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    titled(
                        R.string.design_section_sentence,
                        listOf(
                            SettingKeys.AssociationSentenceWordlattice.KEY,
                            SettingKeys.AssociationSentenceNeuralKeyboard.KEY,
                            SettingKeys.AndroidNextWords.KEY
                        ),
                        listOf(OPTIONAL_RESOURCES)
                    ),
                    titled(
                        R.string.design_section_candidate_opt,
                        listOf(
                            SettingKeys.AssociationContextCandidateRerank.KEY,
                            SettingKeys.AssociationPrefixCompletion.KEY,
                            SettingKeys.AssociationPrefixCompletionMinChars.KEY,
                            SettingKeys.AssociationSentenceShowNextOnDuplicate.KEY,
                            SettingKeys.AssociationSentenceSourceBadge.KEY,
                            SettingKeys.AndroidUppercaseLiteral.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_cloud,
                        listOf(SettingKeys.GeneralCloudCandidates.KEY)
                    ),
                    titled(
                        R.string.design_section_ai_assistant,
                        listOf(
                            SettingKeys.AiAssistantEnabled.KEY,
                            SettingKeys.AiAssistantCandidatePosition.KEY,
                            SettingKeys.AiAssistantPromptId.KEY,
                            SettingKeys.AiAssistantPromptCustom1.KEY,
                            SettingKeys.AiAssistantPromptCustom2.KEY,
                            SettingKeys.AiAssistantPromptCustom3.KEY,
                            SettingKeys.AiAssistantCandidateLimit.KEY,
                            SettingKeys.AiAssistantJsonMode.KEY,
                            SettingKeys.AiAssistantThinking.KEY
                        ),
                        listOf(AI_ACCOUNT)
                    )
                )
        )
    private val translation =
        DesignPage(
            "translation",
            R.string.design_page_translation,
            R.drawable.ic_design_translate,
            R.string.design_page_translation_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    titled(
                        R.string.design_section_translate_box,
                        listOf(SettingKeys.AndroidTranslateBox.KEY, SettingKeys.AndroidTranslateBoxProvider.KEY)
                    ),
                    titled(
                        R.string.design_section_cn_candidates,
                        listOf(
                            SettingKeys.GeneralCandidateTranslations.KEY,
                            SettingKeys.TranslationProvider.KEY,
                            SettingKeys.TencentTmtTargetLanguage.KEY,
                            SettingKeys.GeneralCandidateTranslationPhonetics.KEY,
                            SettingKeys.GeneralCandidateTranslationShowPos.KEY,
                            SettingKeys.GeneralCandidateTranslationSingleSense.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_en_candidates,
                        listOf(
                            SettingKeys.GeneralEnglishCandidateTranslations.KEY,
                            SettingKeys.TranslationEnglishProvider.KEY,
                            SettingKeys.TranslationEnglishTargetLanguage.KEY,
                            SettingKeys.GeneralEnglishCandidateTranslationShowPos.KEY,
                            SettingKeys.GeneralEnglishCandidatePhonetics.KEY,
                            SettingKeys.GeneralEnglishCandidateTranslationSingleSense.KEY,
                            SettingKeys.AndroidAutoCapitalize.KEY,
                            SettingKeys.InputEnglishCommitWithSpace.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_translation_services,
                        listOf(
                            SettingKeys.TencentTmtRegion.KEY,
                            SettingKeys.BilibiliTranslateModel.KEY,
                            SecretKeys.TencentTmtSecretId.KEY,
                            SecretKeys.TencentTmtSecretKey.KEY,
                            SecretKeys.AliyunMtSecretId.KEY,
                            SecretKeys.AliyunMtSecretKey.KEY,
                            SecretKeys.NiutransAppId.KEY,
                            SecretKeys.NiutransApikey.KEY,
                            SettingKeys.CustomTranslationEndpoint.KEY,
                            SecretKeys.CustomTranslationApiKey.KEY
                        ),
                        listOf(TRANSLATION_FILE)
                    )
                )
        )
    private val shortcut =
        DesignPage(
            "shortcut",
            R.string.design_page_shortcut,
            R.drawable.ic_design_keyboard_command_key,
            R.string.design_page_shortcut_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    titled(
                        R.string.design_section_gesture,
                        listOf(
                            SettingKeys.AndroidLanguageKeyPlainEnglish.KEY,
                            SettingKeys.AndroidDoubleSpacePeriod.KEY,
                            SettingKeys.AndroidSwipeSymbolDirection.KEY,
                            SettingKeys.AndroidSwipeSymbolFeedback.KEY,
                            SettingKeys.AndroidSpaceSwipeCursor.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_hardware,
                        listOf(
                            SettingKeys.KeybindingsSwitchLanguageShift.KEY,
                            SettingKeys.KeybindingsSwitchLanguageCtrl.KEY,
                            SettingKeys.KeybindingsSwitchLanguageCtrlAltSpace.KEY,
                            SettingKeys.KeybindingsLanguageSwitchTarget.KEY,
                            SettingKeys.KeybindingsToggleJapaneseCtrlShiftR.KEY,
                            SettingKeys.KeybindingsToggleCharacterSetCtrlShiftF.KEY,
                            SettingKeys.KeybindingsToggleEnglishCandidates.KEY,
                            SettingKeys.KeybindingsToggleFullWidth.KEY,
                            SettingKeys.KeybindingsTogglePunctuation.KEY,
                            SettingKeys.KeybindingsCommitPinyinShiftEnter.KEY,
                            SettingKeys.VoiceInputHotkeyRalt.KEY,
                            SettingKeys.VoiceInputHotkeyCtrlF9.KEY,
                            SettingKeys.VoiceInputHotkeyCtrlWin.KEY,
                            SettingKeys.VoiceInputHotkeyRctrlRalt.KEY
                        ),
                        listOf(VIM_APPS),
                        HardwareRows.keys
                    ),
                    titled(
                        R.string.design_section_hardware_select,
                        listOf(
                            SettingKeys.GeneralPagingCommaPeriod.KEY,
                            SettingKeys.GeneralPagingMinusEqual.KEY,
                            SettingKeys.GeneralCandidateArrowNavigation.KEY,
                            SettingKeys.GeneralPagingBrackets.KEY,
                            SettingKeys.GeneralPagingTab.KEY,
                            SettingKeys.GeneralPagingPageUpDown.KEY,
                            SettingKeys.InputSecondThirdShift.KEY,
                            SettingKeys.InputSecondThirdCtrl.KEY,
                            SettingKeys.InputSecondThirdSemicolonQuote.KEY,
                            SettingKeys.InputQuanpinQuoteSelectsThird.KEY,
                            SettingKeys.InputWordToCharacter.KEY,
                            SettingKeys.InputWordToCharacterKeys.KEY
                        ),
                        groups = HardwareRows.selection
                    )
                )
        )
    private val dict = DesignPage(
        "dict",
        R.string.design_page_dict,
        R.drawable.ic_design_menu_book,
        R.string.design_page_dict_summary,
        DesignKind.OPEN,
        target = DICT_TARGET
    )
    private val appearance =
        DesignPage(
            "appearance",
            R.string.design_page_appearance,
            R.drawable.ic_design_palette,
            R.string.design_page_appearance_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    titled(
                        R.string.design_section_theme,
                        listOf(
                            SettingKeys.AppearanceThemeMode.KEY,
                            SettingKeys.AppearanceThemeSettings.KEY,
                            SettingKeys.AndroidThemeAuto.KEY,
                            SettingKeys.AndroidThemeSeed.KEY,
                            SettingKeys.AppearanceSettingsTraditional.KEY,
                            SettingKeys.AndroidKeyboardTheme.KEY
                        ),
                        listOf(SKIN_TARGET)
                    ),
                    titled(
                        R.string.design_section_candidate_bar,
                        listOf(
                            SettingKeys.AndroidExpandedGridColumns.KEY,
                            SettingKeys.AndroidShowCandidateComment.KEY,
                            SettingKeys.AppearanceFirstCandidateBackground.KEY,
                            SettingKeys.AppearanceCandTextColor.KEY,
                            SettingKeys.AppearanceFirstCandidateTextColor.KEY,
                            SettingKeys.AppearanceCandidateAiBadgeStyle.KEY,
                            SettingKeys.AppearanceFontSize.KEY,
                            SettingKeys.AndroidCandidateBarHeight.KEY,
                            SettingKeys.AndroidToolbarLayout.KEY,
                            SettingKeys.AppearanceFont.KEY,
                            SettingKeys.AppearanceEnglishFont.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_preedit,
                        listOf(
                            SettingKeys.AppearanceCandidateWindowPreeditStyle.KEY,
                            SettingKeys.AndroidPreeditCaret.KEY,
                            SettingKeys.AppearanceCandidateWindowPreeditShuangpinQuanpin.KEY,
                            SettingKeys.AppearanceTsfPreeditStyle.KEY,
                            SettingKeys.AppearanceTsfPreeditShuangpinQuanpin.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_keyboard,
                        listOf(
                            SettingKeys.AndroidKeyBorder.KEY,
                            SettingKeys.AndroidKeyBorderStroke.KEY,
                            SettingKeys.AndroidKeyRadius.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_layout,
                        listOf(SettingKeys.AndroidKeyboardType.KEY)
                    ),
                    titled(
                        R.string.design_section_size,
                        listOf(
                            SettingKeys.AndroidKeyboardHeightPercent.KEY,
                            SettingKeys.AndroidKeySize.KEY,
                            SettingKeys.AndroidKeyLetterSize.KEY,
                            SettingKeys.AndroidKeyLabelSize.KEY,
                            SettingKeys.AndroidKeyHMargin.KEY,
                            SettingKeys.AndroidKeyVMargin.KEY,
                            SettingKeys.AndroidKeyboardBottomLift.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_keys,
                        listOf(
                            SettingKeys.AndroidLetterKeyCase.KEY,
                            SettingKeys.AndroidNineKeyLetterCase.KEY,
                            SettingKeys.AndroidSpaceLabel.KEY,
                            SettingKeys.AndroidVoiceKey.KEY,
                            SettingKeys.AndroidPopupOnKeyPress.KEY,
                            SettingKeys.AndroidSymbolNumberKeys.KEY,
                            SettingKeys.AndroidKeyCornerHints.KEY,
                            SettingKeys.AndroidShiftCornerHint.KEY,
                            SettingKeys.AndroidLongPressDelay.KEY,
                            SettingKeys.AndroidKeepUppercase.KEY,
                            SettingKeys.AndroidCandidateSwipePaging.KEY
                        ),
                        listOf(SWIPE_SYMBOLS)
                    ),
                    titled(
                        R.string.design_section_nine_key,
                        listOf(
                            SettingKeys.AndroidNineKeyPrecise.KEY,
                            SettingKeys.AndroidGridHelpcode.KEY,
                            SettingKeys.AndroidQuanpinHelpcodeStrict.KEY
                        ),
                        listOf(NINE_KEY_MARKS)
                    ),
                    titled(
                        R.string.design_section_feedback,
                        listOf(
                            SettingKeys.AndroidHapticMode.KEY,
                            SettingKeys.AndroidSoundMode.KEY,
                            SettingKeys.AndroidSoundVolume.KEY,
                            SettingKeys.AndroidVibrateMs.KEY,
                            SettingKeys.AndroidVibrateAmplitude.KEY,
                            SettingKeys.AndroidVibrateLongMs.KEY
                        )
                    )
                )
        )
    private val skin = DesignPage(
        "skin",
        R.string.design_page_skin,
        R.drawable.ic_design_checkroom,
        R.string.design_page_skin_summary,
        DesignKind.OPEN,
        target = SKIN_TARGET
    )
    private val toolbar = DesignPage(
        "toolbar",
        R.string.design_page_toolbar,
        R.drawable.ic_design_bottom_navigation,
        R.string.design_page_toolbar_summary,
        DesignKind.OPEN,
        target = TOOLBAR_TARGET
    )
    private val voice =
        DesignPage(
            "voice",
            R.string.design_page_voice,
            R.drawable.ic_design_mic,
            R.string.design_page_voice_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    DesignSection(
                        0,
                        listOf(
                            SettingKeys.VoiceInputVoiceInput.KEY,
                            SettingKeys.VoiceInputLanguage.KEY,
                            SettingKeys.VoiceInputHotkeyHoldSpaceLock.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_voice_service,
                        listOf(
                            SettingKeys.VoiceInputAsrProvider.KEY,
                            SettingKeys.VoiceInputLocalAsrModel.KEY,
                            SettingKeys.VoiceInputAsrEndpoint.KEY,
                            SettingKeys.VoiceInputAsrModel.KEY,
                            SettingKeys.VoiceInputDoubaoAuthMode.KEY,
                            SecretKeys.VoiceInputAsrAppKey.KEY,
                            SettingKeys.VoiceInputAsrResourceId.KEY,
                            SecretKeys.VoiceInputAsrTokenDoubao.KEY,
                            SecretKeys.VoiceInputAsrTokenOpenai.KEY,
                            SecretKeys.VoiceInputAsrTokenSiliconflow.KEY,
                            SecretKeys.VoiceInputAsrTokenGroq.KEY,
                            SecretKeys.VoiceInputAsrTokenZhipu.KEY,
                            SecretKeys.VoiceInputAsrTokenMinimax.KEY,
                            SecretKeys.VoiceInputAsrTokenCustom.KEY
                        ),
                        listOf(VOICE_CHECK)
                    ),
                    titled(
                        R.string.design_section_voice_doubao,
                        listOf(
                            SettingKeys.VoiceInputDoubaoEnableNonstream.KEY,
                            SettingKeys.VoiceInputDoubaoEnableItn.KEY,
                            SettingKeys.VoiceInputDoubaoEnablePunc.KEY,
                            SettingKeys.VoiceInputDoubaoEnableDdc.KEY,
                            SettingKeys.VoiceInputDoubaoBoostingTableId.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_voice_polish,
                        listOf(
                            SettingKeys.VoiceInputPolishText.KEY,
                            SettingKeys.VoiceInputPolishProvider.KEY,
                            SettingKeys.VoiceInputPolishThinking.KEY,
                            SettingKeys.VoiceInputPolishPromptId.KEY,
                            SettingKeys.VoiceInputPolishPromptCustom1.KEY,
                            SettingKeys.VoiceInputPolishPromptCustom2.KEY,
                            SettingKeys.VoiceInputPolishPromptCustom3.KEY,
                            SettingKeys.VoiceInputPolishEndpoint.KEY,
                            SettingKeys.VoiceInputPolishModel.KEY,
                            SecretKeys.VoiceInputPolishTokenDeepseek.KEY,
                            SecretKeys.VoiceInputPolishTokenSiliconflow.KEY,
                            SecretKeys.VoiceInputPolishTokenOpenai.KEY,
                            SecretKeys.VoiceInputPolishTokenGroq.KEY,
                            SecretKeys.VoiceInputPolishTokenMinimax.KEY,
                            SecretKeys.VoiceInputPolishTokenMoonshot.KEY,
                            SecretKeys.VoiceInputPolishTokenZhipu.KEY,
                            SecretKeys.VoiceInputPolishTokenDashscope.KEY,
                            SecretKeys.VoiceInputPolishTokenVolcengine.KEY,
                            SecretKeys.VoiceInputPolishTokenOpenrouter.KEY,
                            SecretKeys.VoiceInputPolishTokenCustom.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_voice_recording,
                        listOf(
                            SettingKeys.VoiceInputStartSound.KEY,
                            SettingKeys.VoiceInputEndSound.KEY,
                            SettingKeys.AndroidVoiceStartVibration.KEY,
                            SettingKeys.VoiceInputStreamInlinePreedit.KEY
                        )
                    )
                )
        )
    private val handwriting =
        DesignPage(
            "handwriting",
            R.string.design_page_handwriting,
            R.drawable.ic_design_draw,
            R.string.design_page_handwriting_summary,
            DesignKind.SETTINGS,
            sections =
                listOf(
                    titled(
                        R.string.design_section_handwriting,
                        listOf(
                            SettingKeys.AndroidHandwritingEnabled.KEY,
                            SettingKeys.AndroidHandwritingLanguage.KEY
                        )
                    ),
                    titled(
                        R.string.design_section_strokes,
                        listOf(SettingKeys.AndroidHandwritingStrokeWidth.KEY)
                    )
                )
        )
    private val tools = DesignPage(
        "tools",
        R.string.design_page_tools,
        R.drawable.ic_design_construction,
        R.string.design_page_tools_summary,
        DesignKind.SETTINGS,
        sections = listOf(
            titled(
                R.string.design_section_clipboard,
                listOf(
                    SettingKeys.UtilityClipboardHistory.KEY,
                    SettingKeys.AndroidClipboardOffer.KEY,
                    SettingKeys.AndroidClipboardLimit.KEY
                )
            ),
            titled(
                R.string.design_section_mixed,
                listOf(
                    SettingKeys.GeneralCnEnMixedInput.KEY,
                    SettingKeys.GeneralEmojiMixedInput.KEY,
                    SettingKeys.UtilityMixedCandidates.KEY,
                    SettingKeys.AndroidNineKeyEnglish.KEY,
                    SettingKeys.GeneralCnEnMixedInputMinChars.KEY,
                    SettingKeys.GeneralCnEnMixedInputFirstPageCount.KEY,
                    SettingKeys.GeneralKaomojiMixedInput.KEY,
                    SettingKeys.GeneralSymbolMixedInput.KEY,
                    SettingKeys.UtilityDateTimeCandidates.KEY,
                    SettingKeys.UtilityQuickPhraseCandidates.KEY,
                    SettingKeys.UtilityDateTimeMenu.KEY,
                    SettingKeys.UtilityQuickPhraseFrequency.KEY
                )
            ),
            titled(
                R.string.design_section_quick,
                listOf(
                    SettingKeys.UtilityVMode.KEY,
                    SettingKeys.UtilityQuickPhrase.KEY,
                    SettingKeys.UtilityCommand.KEY,
                    SettingKeys.UtilityDateTimeMode.KEY,
                    SettingKeys.UtilitySymbolMode.KEY,
                    SettingKeys.UtilityEmojiMode.KEY,
                    SettingKeys.UtilityKaomojiMode.KEY,
                    SettingKeys.UtilityJianpinMode.KEY,
                    SettingKeys.UtilityRadicalMode.KEY,
                    SettingKeys.UtilityYMode.KEY,
                    SettingKeys.UtilityRMode.KEY
                )
            )
        )
    )
    private val stats = DesignPage(
        "stats",
        R.string.design_page_stats,
        R.drawable.ic_design_monitoring,
        R.string.design_page_stats_summary,
        DesignKind.OPEN,
        target = STATS_TARGET
    )
    private val sync = DesignPage(
        "sync",
        R.string.design_page_sync,
        R.drawable.ic_design_sync,
        R.string.design_page_sync_summary,
        DesignKind.OPEN,
        target = SYNC_TARGET
    )
    private val help = DesignPage(
        "help",
        R.string.design_page_help,
        R.drawable.ic_design_help,
        R.string.design_page_help_summary,
        DesignKind.HELP
    )
    private val about = DesignPage(
        "about",
        R.string.design_page_about,
        R.drawable.ic_design_info,
        R.string.design_page_about_summary,
        DesignKind.ABOUT,
        target = UPDATE
    )
    private val feedback = DesignPage(
        "feedback",
        R.string.design_page_feedback,
        R.drawable.ic_design_rate_review,
        R.string.design_page_feedback_summary,
        DesignKind.FEEDBACK
    )
    private val advanced = DesignPage(
        "advanced",
        R.string.design_page_advanced,
        R.drawable.ic_design_tune,
        R.string.design_page_advanced_summary,
        DesignKind.SETTINGS,
        sections = listOf(
            extra(R.string.design_section_default_ime),
            auto(
                listOf(SettingKeys.NetworkProxyMode.KEY, SettingKeys.NetworkProxyServer.KEY),
                listOf(CREDENTIAL_RESET)
            ),
            extra(R.string.design_section_user_data, BACKUP, RELEASED_DATA, PACKS),
            titled(
                R.string.design_section_logs,
                listOf(SettingKeys.GeneralDiagnosticLog.KEY),
                listOf(DIAGNOSTIC_LOG)
            )
        )
    )

    val all: List<DesignPage> = listOf(
        input, helpcode, ai, translation, shortcut, dict,
        appearance, skin, toolbar,
        voice, handwriting, tools,
        stats, sync,
        help, about, feedback,
        advanced
    )

    fun groups(): List<Pair<Int, List<DesignPage>>> = listOf(
        R.string.settings_group_input to listOf(input, helpcode, ai, translation, shortcut, dict),
        R.string.settings_group_personal to listOf(appearance, skin, toolbar),
        R.string.settings_group_tools to listOf(voice, handwriting, tools),
        R.string.settings_group_data to listOf(stats, sync),
        R.string.settings_group_support to listOf(help, about, feedback),
        R.string.settings_group_other to listOf(advanced)
    )

    private val details: List<DesignPage> = listOf(typo, fuzzy)

    fun of(id: String?): DesignPage? = when (id) {
        null -> null
        "screenkb" -> appearance
        else -> (all + details).firstOrNull { it.id == id }
    }

    fun pageOfKey(key: String?): DesignPage? =
        if (key == null) null else (all + details).firstOrNull { page -> page.sections.any { key in it.keys } }

    fun pageOfExternal(anchor: String?): DesignPage? = if (anchor == null) {
        null
    } else {
        all.firstOrNull { page ->
            page.target == anchor || page.sections.any { anchor in it.extras }
        }
    }
}
