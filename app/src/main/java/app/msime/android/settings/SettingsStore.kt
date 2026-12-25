package app.msime.android.settings

import android.content.Context
import android.content.SharedPreferences

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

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

    fun keyboardType(): Int = getInt(SettingKeys.AndroidKeyboardType.STORAGE, SettingKeys.AndroidKeyboardType.DEFAULT)

    fun setKeyboardType(value: Int) = setInt(SettingKeys.AndroidKeyboardType.STORAGE, value)

    fun chineseScheme(): Int = getInt(SettingKeys.InputSchema.STORAGE, SettingKeys.InputSchema.DEFAULT)

    fun setChineseScheme(value: Int) = setInt(SettingKeys.InputSchema.STORAGE, value)

    fun shuangpinScheme(): Int =
        getInt(SettingKeys.InputShuangpinSchema.STORAGE, SettingKeys.InputShuangpinSchema.DEFAULT)

    fun setShuangpinScheme(value: Int) = setInt(SettingKeys.InputShuangpinSchema.STORAGE, value)

    fun fuzzyRules(): Int = getInt(SettingKeys.AndroidFuzzyRules.STORAGE, SettingKeys.AndroidFuzzyRules.DEFAULT)

    fun setFuzzyRules(value: Int) = setInt(SettingKeys.AndroidFuzzyRules.STORAGE, value)

    fun clipboardEnabled(): Boolean =
        getBool(SettingKeys.UtilityClipboardHistory.STORAGE, SettingKeys.UtilityClipboardHistory.DEFAULT)

    fun clipboardLimit(): Int {
        val limit = getInt(SettingKeys.AndroidClipboardLimit.STORAGE, SettingKeys.AndroidClipboardLimit.DEFAULT)
        return if (limit in
            SettingKeys.AndroidClipboardLimit.ALLOWED
        ) {
            limit
        } else {
            SettingKeys.AndroidClipboardLimit.DEFAULT
        }
    }

    fun quickPhraseEnabled(): Boolean =
        getBool(SettingKeys.UtilityQuickPhraseCandidates.STORAGE, SettingKeys.UtilityQuickPhraseCandidates.DEFAULT)

    fun popupOnKeyPress(): Boolean =
        getBool(SettingKeys.AndroidPopupOnKeyPress.STORAGE, SettingKeys.AndroidPopupOnKeyPress.DEFAULT)

    fun hapticMode(): Int = getInt(SettingKeys.AndroidHapticMode.STORAGE, SettingKeys.AndroidHapticMode.DEFAULT)

    fun soundMode(): Int = getInt(SettingKeys.AndroidSoundMode.STORAGE, SettingKeys.AndroidSoundMode.DEFAULT)

    fun soundVolume(): Int = getInt(SettingKeys.AndroidSoundVolume.STORAGE, SettingKeys.AndroidSoundVolume.DEFAULT)

    fun vibrateMs(): Int = getInt(SettingKeys.AndroidVibrateMs.STORAGE, SettingKeys.AndroidVibrateMs.DEFAULT)

    fun vibrateLongMs(): Int =
        getInt(SettingKeys.AndroidVibrateLongMs.STORAGE, SettingKeys.AndroidVibrateLongMs.DEFAULT)

    fun vibrateAmplitude(): Int =
        getInt(SettingKeys.AndroidVibrateAmplitude.STORAGE, SettingKeys.AndroidVibrateAmplitude.DEFAULT)

    fun longPressDelay(): Int = maxOf(
        SettingKeys.AndroidLongPressDelay.MIN,
        minOf(
            SettingKeys.AndroidLongPressDelay.MAX,
            getInt(SettingKeys.AndroidLongPressDelay.STORAGE, SettingKeys.AndroidLongPressDelay.DEFAULT)
        )
    )

    fun swipeSymbolDirection(): Int =
        getInt(SettingKeys.AndroidSwipeSymbolDirection.STORAGE, SettingKeys.AndroidSwipeSymbolDirection.DEFAULT)

    fun spaceSwipeCursor(): Boolean =
        getBool(SettingKeys.AndroidSpaceSwipeCursor.STORAGE, SettingKeys.AndroidSpaceSwipeCursor.DEFAULT)

    fun keepUppercase(): Boolean =
        getBool(SettingKeys.AndroidKeepUppercase.STORAGE, SettingKeys.AndroidKeepUppercase.DEFAULT)

    fun expandedGridColumns(): Int = maxOf(
        SettingKeys.AndroidExpandedGridColumns.MIN,
        minOf(
            SettingKeys.AndroidExpandedGridColumns.MAX,
            getInt(SettingKeys.AndroidExpandedGridColumns.STORAGE, SettingKeys.AndroidExpandedGridColumns.DEFAULT)
        )
    )

    fun showCandidateComment(): Boolean =
        getBool(SettingKeys.AndroidShowCandidateComment.STORAGE, SettingKeys.AndroidShowCandidateComment.DEFAULT)

    fun proxyMode(): String = SettingKeys.NetworkProxyMode.read(getString(SettingKeys.NetworkProxyMode.STORAGE, null))

    fun setProxyMode(mode: String): Boolean {
        if (mode !in SettingKeys.NetworkProxyMode.VALUES) return false
        setString(SettingKeys.NetworkProxyMode.STORAGE, mode)
        return true
    }

    fun proxyServer(): String =
        getString(SettingKeys.NetworkProxyServer.STORAGE, null) ?: SettingKeys.NetworkProxyServer.DEFAULT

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
        const val PREFS = "msime_settings"

        const val KEYBOARD_26 = 0
        const val KEYBOARD_9 = 1
        const val KEYBOARD_14 = 2
        const val KEYBOARD_18 = 3

        const val SCHEME_QUANPIN = 0
        const val SCHEME_SHUANGPIN = 1
        const val SCHEME_WUBI = 2
        const val SCHEME_ZHUYIN = 3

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
