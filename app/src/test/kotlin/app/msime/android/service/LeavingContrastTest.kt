package app.msime.android.service

import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import app.msime.android.engine.enterMode
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.settings.ChineseScheme
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LeavingContrastTest {
    private fun ServiceHarness.key(code: Int, meta: Int = 0) {
        service.onKeyDown(code, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, meta))
        service.onKeyUp(code, KeyEvent(0, 0, KeyEvent.ACTION_UP, code, 0, meta))
    }

    private fun ServiceHarness.toJapanese() = key(KeyEvent.KEYCODE_R, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)

    private fun ServiceHarness.restart() {
        val info = EditorInfo().also { it.inputType = InputType.TYPE_CLASS_TEXT }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
    }

    private fun ServiceHarness.cursorElsewhere() =
        service.onUpdateSelection(screen.length, screen.length, 0, 0, 0, screen.length)

    private val departures: List<Pair<String, ServiceHarness.() -> Unit>> = listOf(
        "mark" to { press(KeyAction.Punctuation(',')) },
        "hardware mark" to { key(KeyEvent.KEYCODE_1, KeyEvent.META_SHIFT_ON) },
        "enter" to { press(KeyAction.Enter) },
        "hardware enter" to { key(KeyEvent.KEYCODE_ENTER) },
        "hardware shift enter" to { key(KeyEvent.KEYCODE_ENTER, KeyEvent.META_SHIFT_ON) },
        "space" to { press(KeyAction.Space) },
        "hardware space" to { key(KeyEvent.KEYCODE_SPACE) },
        "symbol" to { input.commit("★") },
        "paste" to { input.paste("P") },
        "replace" to { input.replaceComposition("T") },
        "literal" to { input.literal("Q") },
        "language key" to { press(KeyAction.Language) },
        "japanese shortcut" to { toJapanese() },
        "shift tap" to { key(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON) },
        "keyboard hidden" to { service.onFinishInputView(false) },
        "keyboard hidden discarding" to {
            settingsPreferences().edit().putBoolean(SettingKeys.InputDiscardSpellingOnBlur.STORAGE, true).commit()
            service.onFinishInputView(false)
        },
        "cursor moved" to { cursorElsewhere() },
        "new input" to { restart() },
        "back key" to {
            key(KeyEvent.KEYCODE_BACK)
            if (engine.composing()) service.onFinishInputView(false)
        },
        "escape" to { key(KeyEvent.KEYCODE_ESCAPE) },
        "swipe delete" to { press(KeyAction.Delete, KeyboardLayouts.ACTION_SWIPE_LEFT) }
    )

    private fun prepare(numbers: Map<String, Int>) {
        settingsPreferences().edit().clear()
            .putBoolean("keybindings.toggle_japanese_ctrl_shift_r", true)
            .putBoolean("utility.r_mode", true)
            .apply { numbers.forEach { (key, value) -> putInt(key, value) } }
            .commit()
    }

    private fun left(numbers: Map<String, Int> = emptyMap(), compose: ServiceHarness.() -> Unit): List<String> =
        departures.map { (name, depart) ->
            prepare(numbers)
            val harness = ServiceHarness()
            harness.compose()
            val before = harness.screen
            check(harness.engine.composing()) { "nothing composed before $name" }
            harness.depart()
            val after = harness.screen.replace("\n", "\\n")
            val composing = if (harness.engine.composing()) " +" + harness.engine.raw() else ""
            val line = "$name: $before -> $after$composing"
            println("LEFT $line")
            harness.stop()
            line
        }

    private fun ServiceHarness.zhuyin(keys: String) = keys.forEach { press(KeyAction.Zhuyin(it)) }

    private fun ServiceHarness.quick(mode: Char, text: String) {
        check(engine.enterMode(mode)) { "mode $mode refused" }
        type(text)
    }

    @Test
    fun fullPinyin() = assertEquals(FULL_PINYIN, left { type("nihao") })

    @Test
    fun fullPinyinAfterChoosingTheFirstWord() = assertEquals(
        CHOSEN_PREFIX,
        left {
            type("nihao")
            input.select(engine.candidates().indexOfFirst { it.text == "你" })
        }
    )

    @Test
    fun shuangpin() = assertEquals(
        SHUANGPIN,
        left(mapOf("chinese_scheme" to ChineseScheme.SHUANGPIN.stored)) { type("nihc") }
    )

    @Test
    fun wubi() = assertEquals(WUBI, left(mapOf("chinese_scheme" to ChineseScheme.WUBI.stored)) { type("gg") })

    @Test
    fun nineKeys() = assertEquals(
        NINE_KEYS,
        left(mapOf("keyboard_type" to SettingsStore.KEYBOARD_9)) {
            press(KeyAction.Digit('6'))
            press(KeyAction.Digit('4'))
        }
    )

    @Test
    fun zhuyinConverted() = assertEquals(
        ZHUYIN_CONVERTED,
        left(mapOf("chinese_scheme" to ChineseScheme.ZHUYIN.stored)) { zhuyin("su3cl3") }
    )

    @Test
    fun zhuyinUnfinished() = assertEquals(
        ZHUYIN_UNFINISHED,
        left(mapOf("chinese_scheme" to ChineseScheme.ZHUYIN.stored)) { zhuyin("su3c") }
    )

    @Test
    fun japanese() = assertEquals(
        JAPANESE,
        left {
            toJapanese()
            type("kanak")
        }
    )

    @Test
    fun japaneseWithTheCaretInTheMiddle() = assertEquals(
        JAPANESE_CARET,
        left {
            toJapanese()
            type("kana")
            input.swipeSpace(KeyboardLayouts.ACTION_SWIPE_LEFT)
        }
    )

    @Test
    fun english() = assertEquals(
        ENGLISH,
        left {
            press(KeyAction.Language)
            type("ok")
        }
    )

    @Test
    fun calculatorMode() = assertEquals(CALCULATOR_MODE, left { quick('V', "12") })

    @Test
    fun temporaryEnglishMode() = assertEquals(TEMPORARY_ENGLISH, left { quick('Y', "ok") })

    @Test
    fun temporaryJapaneseMode() = assertEquals(TEMPORARY_JAPANESE, left { quick('R', "ka") })

    @Test
    fun aSoftKeyAfterHardwareLettersOnNineKeysKeepsThem() {
        prepare(mapOf("keyboard_type" to SettingsStore.KEYBOARD_9))
        val harness = ServiceHarness()
        harness.key(KeyEvent.KEYCODE_N)
        harness.key(KeyEvent.KEYCODE_I)
        harness.press(KeyAction.Shift)
        assertEquals("ni", harness.screen)
        assertFalse(harness.engine.composing())
    }

    private companion object {
        val FULL_PINYIN = listOf(
            "mark: ni'hao -> 你好，",
            "hardware mark: ni'hao -> 你好！",
            "enter: ni'hao -> nihao",
            "hardware enter: ni'hao -> nihao",
            "hardware shift enter: ni'hao -> nihao",
            "space: ni'hao -> 你好",
            "hardware space: ni'hao -> 你好",
            "symbol: ni'hao -> 你好★",
            "paste: ni'hao -> 你好P",
            "replace: ni'hao -> T",
            "literal: ni'hao -> 你好Q",
            "language key: ni'hao -> nihao",
            "japanese shortcut: ni'hao -> nihao",
            "shift tap: ni'hao -> nihao",
            "keyboard hidden: ni'hao -> nihao",
            "keyboard hidden discarding: ni'hao -> ",
            "cursor moved: ni'hao -> nihao",
            "new input: ni'hao -> nihao",
            "back key: ni'hao -> nihao",
            "escape: ni'hao -> ",
            "swipe delete: ni'hao -> "
        )
        val CHOSEN_PREFIX = listOf(
            "mark: 你 hao -> 你好，",
            "hardware mark: 你 hao -> 你好！",
            "enter: 你 hao -> 你hao",
            "hardware enter: 你 hao -> 你hao",
            "hardware shift enter: 你 hao -> 你hao",
            "space: 你 hao -> 你好",
            "hardware space: 你 hao -> 你好",
            "symbol: 你 hao -> 你好★",
            "paste: 你 hao -> 你好P",
            "replace: 你 hao -> 你T",
            "literal: 你 hao -> 你好Q",
            "language key: 你 hao -> 你hao",
            "japanese shortcut: 你 hao -> 你hao",
            "shift tap: 你 hao -> 你hao",
            "keyboard hidden: 你 hao -> 你hao",
            "keyboard hidden discarding: 你 hao -> 你",
            "cursor moved: 你 hao -> 你hao",
            "new input: 你 hao -> 你hao",
            "back key: 你 hao -> 你hao",
            "escape: 你 hao -> 你",
            "swipe delete: 你 hao -> "
        )
        val SHUANGPIN = listOf(
            "mark: ni'hc -> 你好，",
            "hardware mark: ni'hc -> 你好！",
            "enter: ni'hc -> nihc",
            "hardware enter: ni'hc -> nihc",
            "hardware shift enter: ni'hc -> nihao",
            "space: ni'hc -> 你好",
            "hardware space: ni'hc -> 你好",
            "symbol: ni'hc -> 你好★",
            "paste: ni'hc -> 你好P",
            "replace: ni'hc -> T",
            "literal: ni'hc -> 你好Q",
            "language key: ni'hc -> nihc",
            "japanese shortcut: ni'hc -> nihc",
            "shift tap: ni'hc -> nihc",
            "keyboard hidden: ni'hc -> nihc",
            "keyboard hidden discarding: ni'hc -> ",
            "cursor moved: ni'hc -> nihc",
            "new input: ni'hc -> nihc",
            "back key: ni'hc -> nihc",
            "escape: ni'hc -> ",
            "swipe delete: ni'hc -> "
        )
        val WUBI = listOf(
            "mark: gg -> 五，",
            "hardware mark: gg -> 五！",
            "enter: gg -> 五\\n",
            "hardware enter: gg -> gg",
            "hardware shift enter: gg -> gg",
            "space: gg -> 五",
            "hardware space: gg -> 五",
            "symbol: gg -> 五★",
            "paste: gg -> 五P",
            "replace: gg -> T",
            "literal: gg -> 五Q",
            "language key: gg -> gg",
            "japanese shortcut: gg -> gg",
            "shift tap: gg -> gg",
            "keyboard hidden: gg -> gg",
            "keyboard hidden discarding: gg -> ",
            "cursor moved: gg -> gg",
            "new input: gg -> gg",
            "back key: gg -> gg",
            "escape: gg -> ",
            "swipe delete: gg -> "
        )
        val NINE_KEYS = listOf(
            "mark: ni -> 你，",
            "hardware mark: ni -> 你！",
            "enter: ni -> ni",
            "hardware enter: ni -> ni",
            "hardware shift enter: ni -> ni",
            "space: ni -> 你",
            "hardware space: ni -> 你",
            "symbol: ni -> 你★",
            "paste: ni -> 你P",
            "replace: ni -> T",
            "literal: ni -> 你Q",
            "language key: ni -> ni",
            "japanese shortcut: ni -> ni",
            "shift tap: ni -> ni",
            "keyboard hidden: ni -> ni",
            "keyboard hidden discarding: ni -> ",
            "cursor moved: ni -> ni",
            "new input: ni -> ni",
            "back key: ni -> ni",
            "escape: ni -> ",
            "swipe delete: ni -> "
        )
        val ZHUYIN_CONVERTED = listOf(
            "mark: 你好 -> 你好，",
            "hardware mark: 你好 -> 你好",
            "enter: 你好 -> 你好",
            "hardware enter: 你好 -> 你好",
            "hardware shift enter: 你好 -> 你好",
            "space: 你好 -> 你好",
            "hardware space: 你好 -> 你好 +su3cl3",
            "symbol: 你好 -> 你好★",
            "paste: 你好 -> 你好P",
            "replace: 你好 -> T",
            "literal: 你好 -> 你好Q",
            "language key: 你好 -> 你好",
            "japanese shortcut: 你好 -> 你好",
            "shift tap: 你好 -> 你好",
            "keyboard hidden: 你好 -> 你好",
            "keyboard hidden discarding: 你好 -> ",
            "cursor moved: 你好 -> 你好",
            "new input: 你好 -> 你好",
            "back key: 你好 -> 你好",
            "escape: 你好 -> ",
            "swipe delete: 你好 -> "
        )
        val ZHUYIN_UNFINISHED = listOf(
            "mark: 你ㄏ -> 你，",
            "hardware mark: 你ㄏ -> 你",
            "enter: 你ㄏ -> 你",
            "hardware enter: 你ㄏ -> 你",
            "hardware shift enter: 你ㄏ -> 你",
            "space: 你ㄏ -> 你ㄏ +su3c ",
            "hardware space: 你ㄏ -> 你ㄏ +su3c ",
            "symbol: 你ㄏ -> 你★",
            "paste: 你ㄏ -> 你P",
            "replace: 你ㄏ -> T",
            "literal: 你ㄏ -> 你Q",
            "language key: 你ㄏ -> 你ㄏ",
            "japanese shortcut: 你ㄏ -> 你ㄏ",
            "shift tap: 你ㄏ -> 你ㄏ",
            "keyboard hidden: 你ㄏ -> 你ㄏ",
            "keyboard hidden discarding: 你ㄏ -> ",
            "cursor moved: 你ㄏ -> 你ㄏ",
            "new input: 你ㄏ -> 你ㄏ",
            "back key: 你ㄏ -> 你ㄏ",
            "escape: 你ㄏ -> ",
            "swipe delete: 你ㄏ -> "
        )
        val JAPANESE_CARET = listOf(
            "mark: かな -> かな、",
            "hardware mark: かな -> かな！",
            "enter: かな -> kana",
            "hardware enter: かな -> kana",
            "hardware shift enter: かな -> kana",
            "space: かな -> かな +na",
            "hardware space: かな -> かな +na",
            "symbol: かな -> かな★",
            "paste: かな -> かなP",
            "replace: かな -> T",
            "literal: かな -> かなQ",
            "language key: かな -> かな",
            "japanese shortcut: かな -> かな",
            "shift tap: かな -> かな",
            "keyboard hidden: かな -> かな",
            "keyboard hidden discarding: かな -> ",
            "cursor moved: かな -> かな",
            "new input: かな -> かな",
            "back key: かな -> かな",
            "escape: かな -> ",
            "swipe delete: かな -> "
        )
        val JAPANESE = listOf(
            "mark: かなk -> かなk、",
            "hardware mark: かなk -> かなk！",
            "enter: かなk -> kanak",
            "hardware enter: かなk -> kanak",
            "hardware shift enter: かなk -> kanak",
            "space: かなk -> かなk +k",
            "hardware space: かなk -> かなk +k",
            "symbol: かなk -> かなk★",
            "paste: かなk -> かなkP",
            "replace: かなk -> T",
            "literal: かなk -> かなkQ",
            "language key: かなk -> かなk",
            "japanese shortcut: かなk -> かなk",
            "shift tap: かなk -> かなk",
            "keyboard hidden: かなk -> かなk",
            "keyboard hidden discarding: かなk -> ",
            "cursor moved: かなk -> かなk",
            "new input: かなk -> かなk",
            "back key: かなk -> かなk",
            "escape: かなk -> ",
            "swipe delete: かなk -> "
        )
        val ENGLISH = listOf(
            "mark: ok -> ok,",
            "hardware mark: ok -> ok!",
            "enter: ok -> ok\\n",
            "hardware enter: ok -> ok",
            "hardware shift enter: ok -> ok",
            "space: ok -> ok ",
            "hardware space: ok -> ok ",
            "symbol: ok -> ok★",
            "paste: ok -> okP",
            "replace: ok -> T",
            "literal: ok -> okQ",
            "language key: ok -> ok",
            "japanese shortcut: ok -> ok",
            "shift tap: ok -> ok",
            "keyboard hidden: ok -> ok",
            "keyboard hidden discarding: ok -> ",
            "cursor moved: ok -> ok",
            "new input: ok -> ok",
            "back key: ok -> ok",
            "escape: ok -> ",
            "swipe delete: ok -> "
        )
        val CALCULATOR_MODE = listOf(
            "mark: V12 -> V12,",
            "hardware mark: V12 -> V12！",
            "enter: V12 -> V12",
            "hardware enter: V12 -> V12",
            "hardware shift enter: V12 -> V12",
            "space: V12 -> V12",
            "hardware space: V12 -> V12",
            "symbol: V12 -> V12★",
            "paste: V12 -> V12P",
            "replace: V12 -> T",
            "literal: V12 -> V12Q",
            "language key: V12 -> ",
            "japanese shortcut: V12 -> ",
            "shift tap: V12 -> ",
            "keyboard hidden: V12 -> V12",
            "keyboard hidden discarding: V12 -> ",
            "cursor moved: V12 -> V12",
            "new input: V12 -> ",
            "back key: V12 -> ",
            "escape: V12 -> ",
            "swipe delete: V12 -> "
        )
        val TEMPORARY_ENGLISH = listOf(
            "mark: Yok -> ok，",
            "hardware mark: Yok -> ok！",
            "enter: Yok -> Yok",
            "hardware enter: Yok -> Yok",
            "hardware shift enter: Yok -> Yok",
            "space: Yok -> ok ",
            "hardware space: Yok -> ok ",
            "symbol: Yok -> ok★",
            "paste: Yok -> okP",
            "replace: Yok -> T",
            "literal: Yok -> okQ",
            "language key: Yok -> ",
            "japanese shortcut: Yok -> ",
            "shift tap: Yok -> ",
            "keyboard hidden: Yok -> Yok",
            "keyboard hidden discarding: Yok -> ",
            "cursor moved: Yok -> Yok",
            "new input: Yok -> ",
            "back key: Yok -> ",
            "escape: Yok -> ",
            "swipe delete: Yok -> "
        )
        val TEMPORARY_JAPANESE = listOf(
            "mark: R'か -> か、",
            "hardware mark: R'か -> か！",
            "enter: R'か -> Rka",
            "hardware enter: R'か -> Rka",
            "hardware shift enter: R'か -> Rka",
            "space: R'か -> か",
            "hardware space: R'か -> か",
            "symbol: R'か -> か★",
            "paste: R'か -> かP",
            "replace: R'か -> T",
            "literal: R'か -> かQ",
            "language key: R'か -> ",
            "japanese shortcut: R'か -> ",
            "shift tap: R'か -> ",
            "keyboard hidden: R'か -> R'か",
            "keyboard hidden discarding: R'か -> ",
            "cursor moved: R'か -> R'か",
            "new input: R'か -> ",
            "back key: R'か -> ",
            "escape: R'か -> ",
            "swipe delete: R'か -> "
        )
    }
}
