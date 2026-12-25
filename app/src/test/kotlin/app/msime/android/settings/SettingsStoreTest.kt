package app.msime.android.settings

import app.msime.android.testing.FakeContext
import app.msime.android.testing.assertMatchesGolden
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsStoreTest {
    private val context = FakeContext()
    private val store = SettingsStore(context)
    private val values get() = context.preferences("msime_settings").values

    private fun snapshot() = with(store) {
        listOf(
            "keyboardType" to keyboardType(),
            "chineseScheme" to chineseScheme(),
            "shuangpinScheme" to shuangpinScheme(),
            "fuzzyRules" to fuzzyRules(),
            "clipboardEnabled" to clipboardEnabled(),
            "clipboardLimit" to clipboardLimit(),
            "quickPhraseEnabled" to quickPhraseEnabled(),
            "popupOnKeyPress" to popupOnKeyPress(),
            "hapticMode" to hapticMode(),
            "soundMode" to soundMode(),
            "soundVolume" to soundVolume(),
            "vibrateMs" to vibrateMs(),
            "vibrateLongMs" to vibrateLongMs(),
            "vibrateAmplitude" to vibrateAmplitude(),
            "longPressDelay" to longPressDelay(),
            "swipeSymbolDirection" to swipeSymbolDirection(),
            "spaceSwipeCursor" to spaceSwipeCursor(),
            "keepUppercase" to keepUppercase(),
            "expandedGridColumns" to expandedGridColumns(),
            "showCandidateComment" to showCandidateComment(),
            "statChars" to statChars(),
            "statKeys" to statKeys(),
            "statMillis" to statMillis()
        ).joinToString("") { "${it.first}=${it.second}\n" }
    }

    @Test
    fun defaultsMatchGolden() {
        assertMatchesGolden("settings-defaults", snapshot())
        assertTrue(values.isEmpty())
    }

    @Test
    fun namesAndNumbersMatchGolden() {
        val names = listOf(
            SettingKeys.AndroidKeyboardType.STORAGE,
            SettingKeys.InputSchema.STORAGE,
            SettingKeys.InputShuangpinSchema.STORAGE,
            SettingKeys.InputWubiSchema.STORAGE,
            SettingKeys.AndroidHelpcodeScheme.STORAGE,
            SettingKeys.AndroidFuzzyRules.STORAGE,
            SettingsStore.K_ENGLISH_MODE,
            SettingKeys.UtilityClipboardHistory.STORAGE,
            SettingKeys.AndroidClipboardLimit.STORAGE,
            SettingsStore.K_QUICK_PHRASES, SettingKeys.UtilityQuickPhraseCandidates.STORAGE, SettingsStore.K_VIBRATE,
            SettingsStore.K_SOUND, SettingKeys.AndroidPopupOnKeyPress.STORAGE, SettingKeys.AndroidHapticMode.STORAGE,
            SettingKeys.AndroidSoundMode.STORAGE,
            SettingKeys.AndroidSoundVolume.STORAGE,
            SettingKeys.AndroidVibrateMs.STORAGE,
            SettingKeys.AndroidVibrateLongMs.STORAGE,
            SettingKeys.AndroidVibrateAmplitude.STORAGE,
            SettingKeys.AndroidLongPressDelay.STORAGE,
            SettingKeys.AndroidSwipeSymbolDirection.STORAGE, SettingKeys.AndroidSpaceSwipeCursor.STORAGE,
            SettingKeys.AndroidKeepUppercase.STORAGE, SettingKeys.AndroidExpandedGridColumns.STORAGE,
            SettingKeys.AndroidShowCandidateComment.STORAGE, SettingsStore.K_STATS_CHARS, SettingsStore.K_STATS_KEYS,
            SettingsStore.K_STATS_MS, SettingsStore.PREFS
        )
        val numbers = listOf(
            SettingsStore.KEYBOARD_26, SettingsStore.KEYBOARD_9, SettingsStore.KEYBOARD_14,
            SettingsStore.KEYBOARD_18, SettingsStore.SCHEME_QUANPIN, SettingsStore.SCHEME_SHUANGPIN,
            SettingsStore.SCHEME_WUBI, SettingsStore.SCHEME_ZHUYIN, SettingsStore.FEEDBACK_FOLLOW_SYSTEM,
            SettingsStore.FEEDBACK_ENABLED, SettingsStore.FEEDBACK_DISABLED, SettingsStore.SWIPE_SYMBOL_NONE,
            SettingsStore.SWIPE_SYMBOL_DOWN, SettingsStore.SWIPE_SYMBOL_UP, SettingKeys.AndroidClipboardLimit.DEFAULT
        )
        assertMatchesGolden(
            "settings-names",
            (names + numbers + SettingKeys.AndroidClipboardLimit.ALLOWED).joinToString("") { "$it\n" }
        )
    }

    @Test
    fun clampedReadsLeaveTheStoredValue() {
        fun clamped(key: String, read: () -> Int, vararg inputs: Int) = inputs.map { input ->
            values[key] = input
            val result = read()
            assertEquals(input, values[key])
            result
        }
        assertEquals(
            listOf(50, 50, 100, 200, 500, 1000),
            clamped("clipboard_limit", { store.clipboardLimit() }, 0, 50, 100, 200, 500, 1000)
        )
        assertEquals(
            listOf(50, 50, 50, 50, 50),
            clamped("clipboard_limit", { store.clipboardLimit() }, Int.MIN_VALUE, 51, 999, 1001, Int.MAX_VALUE)
        )
        assertEquals(
            listOf(100, 100, 101, 700, 700),
            clamped("long_press_delay", { store.longPressDelay() }, -1, 100, 101, 700, 701)
        )
        assertEquals(
            listOf(3, 3, 5, 6, 6),
            clamped("expanded_grid_columns", { store.expandedGridColumns() }, 0, 3, 5, 6, 7)
        )
    }

    @Test
    fun theOldCountersAreReadUntilTheyAreCleared() {
        values["keyboard_type"] = 1
        values["stats_chars"] = 3
        values["stats_keys"] = 2
        values["stats_ms"] = 3_000_001_500L
        assertEquals(3, store.statChars())
        assertEquals(2, store.statKeys())
        assertEquals(3_000_001_500L, store.statMillis())
        store.clearStats()
        assertEquals(0, store.statChars())
        assertEquals(0, store.statKeys())
        assertEquals(0L, store.statMillis())
        assertEquals(mapOf<String, Any>("keyboard_type" to 1), values)
    }
}
