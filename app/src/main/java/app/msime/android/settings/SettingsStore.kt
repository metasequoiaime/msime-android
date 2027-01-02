package app.msime.android.settings

import android.content.Context
import android.content.SharedPreferences

enum class LetterKeyCase { LOWER, UPPER, UPPER_IN_CHINESE }

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        DefaultingPreferences(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    init {
        val radius = SettingKeys.AndroidKeyRadius
        carryOver("key_radius", radius.STORAGE)
        carryOver(radius.MIGRATED_FROM, radius.STORAGE)
        val border = SettingKeys.AndroidKeyBorder
        carryOver(border.MIGRATED_FROM, border.STORAGE)
        val tools = SettingKeys.AndroidToolbarItems
        carryOver(tools.KEY, tools.MIGRATED_FROM)
        carryOver(tools.MIGRATED_FROM, tools.STORAGE)
        val clipboard = SettingKeys.UtilityClipboardHistory
        carryOver(clipboard.MIGRATED_FROM, clipboard.STORAGE)
        val inline = SettingKeys.AppearanceTsfPreeditStyle
        carryOver(inline.KEY, inline.MIGRATED_FROM)
        carryOver(inline.MIGRATED_FROM, inline.STORAGE)
        val emoji = SettingKeys.GeneralEmojiMixedInput
        carryOver("opt_mixed_emoji", emoji.MIGRATED_FROM)
        carryOver(emoji.MIGRATED_FROM, emoji.STORAGE)
        val kaomoji = SettingKeys.GeneralKaomojiMixedInput
        carryOver(kaomoji.MIGRATED_FROM, kaomoji.STORAGE)
        val fullPinyin = SettingKeys.AppearanceCandidateWindowPreeditShuangpinQuanpin
        carryOver(fullPinyin.MIGRATED_FROM, fullPinyin.STORAGE)
        separateShuangpinSpelling()
        val reading = SettingKeys.AndroidShowCandidateComment
        carryOver(reading.MIGRATED_FROM, reading.STORAGE)
        val spaced = SettingKeys.InputSmartPunctuationSpaceConvert
        carryOver(spaced.MIGRATED_FROM, spaced.STORAGE)
        val mark = SettingKeys.QuanpinAutocorrectMarker
        carryOver(mark.MIGRATED_FROM, mark.STORAGE)
        val swapped = SettingKeys.QuanpinAutocorrectTransposition
        carryOver(swapped.MIGRATED_FROM, swapped.STORAGE)
        val nearby = SettingKeys.QuanpinAutocorrectNeighbor
        carryOver(nearby.MIGRATED_FROM, nearby.STORAGE)
        val digit = SettingKeys.InputSmartPunctuationDirectDigit
        carryOver(digit.MIGRATED_FROM, digit.STORAGE)
        val repeated = SettingKeys.InputSmartPunctuationRepeatToChinese
        carryOver(repeated.MIGRATED_FROM, repeated.STORAGE)
        val surplus = SettingKeys.QuanpinAutocorrectInsertion
        carryOver(surplus.MIGRATED_FROM, surplus.STORAGE)
        val wubiMix = SettingKeys.InputWubiMixedPinyin
        carryOver(wubiMix.MIGRATED_FROM, wubiMix.STORAGE)
        val wubiHint = SettingKeys.InputWubiCodeHint
        carryOver(wubiHint.MIGRATED_FROM, wubiHint.STORAGE)
        val handwriting = SettingKeys.AndroidHandwritingEnabled
        carryOver(handwriting.MIGRATED_FROM, handwriting.STORAGE)
    }

    private fun separateShuangpinSpelling() {
        val field = SettingKeys.AppearanceTsfPreeditShuangpinQuanpin
        val published = prefs.getString(field.MIGRATED_FROM, null) ?: return
        val edit = prefs.edit().remove(field.MIGRATED_FROM)
        if (published == "quanpin") {
            val style = SettingKeys.AppearanceTsfPreeditStyle
            edit.putBoolean(field.STORAGE, prefs.getString(style.STORAGE, style.DEFAULT) != "raw")
            edit.putBoolean(SettingKeys.AppearanceCandidateWindowPreeditShuangpinQuanpin.STORAGE, true)
        }
        edit.apply()
    }

    private fun carryOver(published: String, storage: String) {
        if (!prefs.contains(published)) return
        val edit = prefs.edit().remove(published)
        when (val saved = prefs.all[published]) {
            is Boolean -> edit.putBoolean(storage, saved)
            is Int -> edit.putInt(storage, saved)
            is String -> edit.putString(storage, saved)
        }
        edit.apply()
    }

    fun raw(): SharedPreferences = prefs

    fun getInt(key: String, def: Int): Int = prefs.getInt(key, def)

    fun setInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
    }

    fun getBool(key: String, def: Boolean): Boolean = prefs.getBoolean(key, def)

    fun setBool(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
    }

    fun getString(key: String, def: String?): String? = prefs.getString(key, def)

    fun setString(key: String, value: String?) {
        prefs.edit().putString(key, value).apply()
    }

    fun writeStyleValues(values: Map<String, Any?>) {
        val edit = prefs.edit()
        for ((key, value) in values) {
            when (value) {
                null -> edit.remove(key)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is String -> edit.putString(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> throw IllegalArgumentException("no storage for $key")
            }
        }
        edit.apply()
    }

    fun keyboardType(): Int = read(SettingKeys.AndroidKeyboardType)

    fun setKeyboardType(value: Int) = setInt(SettingKeys.AndroidKeyboardType.STORAGE, value)

    fun chineseScheme(): Int = read(SettingKeys.InputSchema)

    fun chosenScheme(): ChineseScheme? = ChineseScheme.of(chineseScheme())

    fun setChineseScheme(value: Int) = setInt(SettingKeys.InputSchema.STORAGE, value)

    fun shuangpinScheme(): Int = read(SettingKeys.InputShuangpinSchema)

    fun setShuangpinScheme(value: Int) = setInt(SettingKeys.InputShuangpinSchema.STORAGE, value)

    fun fuzzyRules(): Int = read(SettingKeys.AndroidFuzzyRules)

    fun setFuzzyRules(value: Int) = setInt(SettingKeys.AndroidFuzzyRules.STORAGE, value)

    fun clipboardEnabled(): Boolean = read(SettingKeys.UtilityClipboardHistory)

    fun clipboardOfferEnabled(): Boolean = read(SettingKeys.AndroidClipboardOffer)

    fun clipboardLimit(): Int {
        val limit = read(SettingKeys.AndroidClipboardLimit)
        return if (limit in
            SettingKeys.AndroidClipboardLimit.ALLOWED
        ) {
            limit
        } else {
            SettingKeys.AndroidClipboardLimit.DEFAULT
        }
    }

    fun quickPhraseEnabled(): Boolean = read(SettingKeys.UtilityQuickPhraseCandidates)

    fun popupOnKeyPress(): Boolean = read(SettingKeys.AndroidPopupOnKeyPress)

    fun keyCornerHints(): Boolean = read(SettingKeys.AndroidKeyCornerHints)

    fun shiftCornerHint(): Boolean = keyCornerHints() && read(SettingKeys.AndroidShiftCornerHint)

    fun letterKeyCase(): LetterKeyCase = when (choose(SettingKeys.AndroidLetterKeyCase)) {
        UPPER -> LetterKeyCase.UPPER
        UPPER_CHINESE -> LetterKeyCase.UPPER_IN_CHINESE
        else -> LetterKeyCase.LOWER
    }

    fun spaceLabelShown(): Boolean = read(SettingKeys.AndroidSpaceLabel)

    fun voiceKeyOnToolbar(): Boolean = choose(SettingKeys.AndroidVoiceKey) == TOOLBAR

    fun nineKeyLettersUpper(): Boolean = choose(SettingKeys.AndroidNineKeyLetterCase) == UPPER

    fun keySize(): Float = read(SettingKeys.AndroidKeySize) / PERCENT

    fun keyLetterScale(): Float = read(SettingKeys.AndroidKeyLetterSize) / PERCENT

    fun keyLabelScale(): Float = read(SettingKeys.AndroidKeyLabelSize) / PERCENT

    fun hapticMode(): Int = read(SettingKeys.AndroidHapticMode)

    fun soundMode(): Int = read(SettingKeys.AndroidSoundMode)

    fun soundVolume(): Int = read(SettingKeys.AndroidSoundVolume)

    fun vibrateMs(): Int = read(SettingKeys.AndroidVibrateMs)

    fun vibrateLongMs(): Int = read(SettingKeys.AndroidVibrateLongMs)

    fun vibrateAmplitude(): Int = read(SettingKeys.AndroidVibrateAmplitude)

    fun longPressDelay(): Int = maxOf(
        SettingKeys.AndroidLongPressDelay.MIN,
        minOf(
            SettingKeys.AndroidLongPressDelay.MAX,
            read(SettingKeys.AndroidLongPressDelay)
        )
    )

    fun swipeSymbolDirection(): Int = read(SettingKeys.AndroidSwipeSymbolDirection)

    fun swipeShowsBubble(): Boolean = read(SettingKeys.AndroidSwipeSymbolFeedback) and SWIPE_BUBBLE != 0

    fun swipeTurnsKey(): Boolean = read(SettingKeys.AndroidSwipeSymbolFeedback) and SWIPE_KEY_FACE != 0

    fun spaceSwipeCursor(): Boolean = read(SettingKeys.AndroidSpaceSwipeCursor)

    fun keepUppercase(): Boolean = read(SettingKeys.AndroidKeepUppercase)

    fun expandedGridColumns(): Int = maxOf(
        SettingKeys.AndroidExpandedGridColumns.MIN,
        minOf(
            SettingKeys.AndroidExpandedGridColumns.MAX,
            read(SettingKeys.AndroidExpandedGridColumns)
        )
    )

    fun showCandidateComment(): Boolean = read(SettingKeys.AndroidShowCandidateComment)

    fun proxyMode(): String = choose(SettingKeys.NetworkProxyMode)

    fun setProxyMode(mode: String): Boolean {
        if (mode !in SettingKeys.NetworkProxyMode.VALUES) return false
        setString(SettingKeys.NetworkProxyMode.STORAGE, mode)
        return true
    }

    fun proxyServer(): String = read(SettingKeys.NetworkProxyServer).orEmpty()

    fun setProxyServer(text: String): Boolean {
        val stored = if (text.isBlank()) "" else ProxyAddress.parse(text)?.toString() ?: return false
        setString(SettingKeys.NetworkProxyServer.STORAGE, stored)
        return true
    }

    fun statChars(): Int = getInt(K_STATS_CHARS, 0)

    fun statKeys(): Int = getInt(K_STATS_KEYS, 0)

    fun statMillis(): Long = prefs.getLong(K_STATS_MS, 0L)

    fun clearStats() {
        prefs.edit().remove(K_STATS_CHARS).remove(K_STATS_KEYS).remove(K_STATS_MS).apply()
    }

    companion object {
        private const val PERCENT = 100f
        private const val UPPER = "upper"
        const val SWIPE_BUBBLE = 1
        const val SWIPE_KEY_FACE = 2
        private const val UPPER_CHINESE = "upper_chinese"
        private const val TOOLBAR = "toolbar"
        const val PREFS = "msime_settings"

        const val KEYBOARD_26 = 0
        const val KEYBOARD_9 = 1
        const val KEYBOARD_14 = 2
        const val KEYBOARD_18 = 3

        const val K_ENGLISH_MODE = "english_mode"
        const val K_QUICK_PHRASES = "quick_phrases"
        const val K_VIBRATE = "vibrate"
        const val K_SOUND = "sound"

        const val FEEDBACK_FOLLOW_SYSTEM = 0
        const val FEEDBACK_ENABLED = 1
        const val FEEDBACK_DISABLED = 2

        const val SWIPE_SYMBOL_NONE = 0
        const val SWIPE_SYMBOL_DOWN = 1
        const val SWIPE_SYMBOL_UP = 2

        const val K_STATS_CHARS = "stats_chars"
        const val K_STATS_KEYS = "stats_keys"
        const val K_STATS_MS = "stats_ms"
    }
}
