/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.content.res.Configuration
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import app.msime.android.R
import app.msime.android.core.MsimeInputService
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayout
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class ServiceWiringContrastTest {
    private val gestures = mapOf(
        KeyboardLayouts.ACTION_TAP to "tap",
        KeyboardLayouts.ACTION_LONG_PRESS to "long",
        KeyboardLayouts.ACTION_SWIPE_LEFT to "left",
        KeyboardLayouts.ACTION_SWIPE_RIGHT to "right",
        KeyboardLayouts.ACTION_SWIPE_UP to "up"
    )

    private val keys: List<KeyAction> = listOf(
        KeyAction.Letter('n'),
        KeyAction.Digit('1'),
        KeyAction.Digit('2'),
        KeyAction.Punctuation(','),
        KeyAction.Punctuation('.'),
        KeyAction.Punctuation('?'),
        KeyAction.Literal("@"),
        KeyAction.Code('e'),
        KeyAction.Group("abc"),
        KeyAction.Separator,
        KeyAction.Zhuyin('1'),
        KeyAction.Kana('a', 'A'),
        KeyAction.ModeLetters,
        KeyAction.Space,
        KeyAction.Delete,
        KeyAction.Enter,
        KeyAction.Shift,
        KeyAction.Language,
        KeyAction.Symbols
    )

    private fun View.all(): List<View> {
        val group = this as? ViewGroup ?: return listOf(this)
        return listOf(this) + (0 until group.childCount).flatMap { group.getChildAt(it).all() }
    }

    private fun texts(view: View) = view.all().filterIsInstance<TextView>()
        .filter { it.visibility == View.VISIBLE }
        .map { it.text.toString() }
        .filter { it.isNotEmpty() }

    private fun read(owner: Any, name: String): Any? = owner.javaClass.getDeclaredField(name)
        .also { it.isAccessible = true }
        .get(owner)

    private fun observe(harness: ServiceHarness): String {
        shadowOf(Looper.getMainLooper()).idle()
        val root = harness.candidateStrip.rootView
        val shown = listOf(
            "chip" to R.id.preedit_chip,
            "toolbar" to R.id.toolbar,
            "bar" to R.id.candidate_view,
            "keys" to R.id.keyboard_view,
            "panel" to R.id.panel_container,
            "expanded" to R.id.expanded_container,
            "editor" to R.id.toolbar_editor
        ).filter { root.findViewById<View>(it.second).visibility == View.VISIBLE }.joinToString("+") { it.first }
        val keyboard: KeyboardView = harness.keyboardView
        val panel = texts(root.findViewById(R.id.panel_container)).take(4)
        return listOf(
            "screen=" + harness.screen,
            "raw=" + harness.engine.raw(),
            "shown=" + shown,
            "layout=" +
                (read(keyboard, "layout") as KeyboardLayout).rows().flatten().take(6).joinToString("") { it.label },
            "shift=" + read(keyboard, "shiftActive"),
            "lang=" + harness.languageMode,
            "popup=" + harness.menu().joinToString(","),
            "panelText=" + panel.joinToString(","),
            "edits=" + harness.edits.filterNot { it.startsWith("setComposingText") }.joinToString(",")
        ).joinToString(" ").replace("\n", "\\n")
    }

    private fun prepare() {
        settingsPreferences().edit().clear().putBoolean("utility.r_mode", true).commit()
    }

    private fun keyTable(before: ServiceHarness.() -> Unit): List<String> = keys.flatMap { key ->
        gestures.map { (gesture, name) ->
            prepare()
            val harness = ServiceHarness()
            harness.before()
            harness.edits.clear()
            harness.keys.onKey(KeyboardLayouts.Key("", "1", key, 1f, false), gesture)
            val line = "$key $name: ${observe(harness)}"
            harness.retire()
            line
        }
    }

    private fun check(expected: List<String>, actual: List<String>) {
        actual.forEach { println("WIRE $it") }
        assertEquals(expected.joinToString("\n"), actual.joinToString("\n"))
    }

    @Test
    fun everyKeyOnAnIdleKeyboard() = check(IDLE, keyTable {})

    @Test
    fun everyKeyWhileComposingPinyin() = check(COMPOSING, keyTable { type("ni") })

    @Test
    fun everyKeyOnAnIdleJapaneseKeyboard() = check(
        JAPANESE,
        keyTable {
            pickLanguage("日文")
        }
    )

    private fun ServiceHarness.info() = EditorInfo().also { it.inputType = InputType.TYPE_CLASS_TEXT }

    private fun ServiceHarness.button(name: String): View =
        candidateStrip.rootView.findViewById<ViewGroup>(R.id.toolbar)
            .all()
            .first { it.contentDescription == name }

    private fun step(
        log: MutableList<String>,
        harness: ServiceHarness,
        name: String,
        run: MsimeInputService.() -> Unit
    ) {
        harness.edits.clear()
        harness.service.run()
        log.add("$name: ${observe(harness)}")
    }

    private fun lifecycle(open: ServiceHarness.() -> Unit): List<String> {
        prepare()
        val harness = ServiceHarness()
        val log = mutableListOf<String>()
        harness.open()
        log.add("opened: ${observe(harness)}")
        step(log, harness, "finish view") { onFinishInputView(false) }
        step(log, harness, "start view restarting") { onStartInputView(harness.info(), true) }
        harness.open()
        step(log, harness, "start view") { onStartInputView(harness.info(), false) }
        harness.open()
        step(log, harness, "start input") { onStartInput(harness.info(), false) }
        harness.open()
        step(log, harness, "trim memory") { onTrimMemory(80) }
        step(log, harness, "configuration") { onConfigurationChanged(Configuration(resources.configuration)) }
        step(log, harness, "selection moved") { onUpdateSelection(0, 0, 0, 0, -1, -1) }
        step(log, harness, "finish input") { onFinishInput() }
        step(log, harness, "rebuild view") {
            onCreateInputView()
            Unit
        }
        harness.stop()
        return log
    }

    @Test
    fun lifecycleWhileComposing() = check(LIFE_COMPOSING, lifecycle { type("ni") })

    @Test
    fun lifecycleWithTheMenuOpen() = check(LIFE_MENU, lifecycle { button("功能菜单").performClick() })

    @Test
    fun lifecycleWithAPanelOpen() = check(LIFE_PANEL, lifecycle { press(KeyAction.Symbols) })

    @Test
    fun lifecycleWithTheCandidatesExpanded() = check(
        LIFE_EXPANDED,
        lifecycle {
            if (!engine.composing()) type("ni")
            keys.onExpand()
        }
    )

    @Test
    fun callbacksArrivingAfterDestroy() {
        val late: List<Pair<String, ServiceHarness.() -> Unit>> = listOf(
            "start input" to { service.onStartInput(info(), false) },
            "start view" to { service.onStartInputView(info(), false) },
            "letter" to { press(KeyAction.Letter('n')) },
            "language" to { press(KeyAction.Language) },
            "selection" to { service.onUpdateSelection(0, 0, 0, 0, -1, -1) },
            "backspace" to { keys.onBackspace() },
            "expand" to { keys.onExpand() },
            "candidate" to { keys.onCandidateSelected(0) },
            "close" to { keys.onClose() },
            "trim memory" to { service.onTrimMemory(80) },
            "finish view" to { service.onFinishInputView(false) },
            "finish input" to { service.onFinishInput() },
            "destroy" to { service.onDestroy() }
        )
        val outcomes = late.map { (name, call) ->
            prepare()
            val harness = ServiceHarness()
            harness.type("ni")
            harness.stop()
            harness.edits.clear()
            val failure = runCatching { harness.call() }.exceptionOrNull()
            failure?.let { error ->
                val frames = error.stackTrace.filter { it.className.startsWith("app.msime") }.take(6)
                println("LATE $name: $error | ${frames.joinToString(" < ") { "${it.methodName}:${it.lineNumber}" }}")
            }
            harness.retire()
            val result = failure?.javaClass?.simpleName ?: "ok"
            "$name: $result edits=${harness.edits.joinToString(",")}"
        }
        check(AFTER_DESTROY, outcomes)
    }

    private companion object {
        val IDLE = listOf(
            "Letter(char=n) tap: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) long: screen=N raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText N",
            "Letter(char=n) left: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) right: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) up: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) tap: screen=， raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Digit(digit=1) long: screen= raw= shown=panel layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) left: screen=， raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Digit(digit=1) right: screen=， raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Digit(digit=1) up: screen=1 raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 1",
            "Digit(digit=2) tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) left: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) right: screen= raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) up: screen=2 raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 2",
            "Punctuation(ascii=,) tap: screen=， raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Punctuation(ascii=,) long: screen=， raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Punctuation(ascii=,) left: screen=， raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Punctuation(ascii=,) right: screen=， raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Punctuation(ascii=,) up: screen=， raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ，",
            "Punctuation(ascii=.) tap: screen=。 raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Punctuation(ascii=.) left: screen=。 raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) right: screen=。 raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) up: screen=。 raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=?) tap: screen=？ raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) long: screen=？ raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) left: screen=？ raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) right: screen=？ raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) up: screen=？ raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Literal(text=@) tap: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) long: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) left: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) right: screen=@ raw= shown=toolbar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) up: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Code(char=e) tap: screen=e raw=e shown=chip+bar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) long: screen=e raw=e shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) left: screen=e raw=e shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) right: screen=e raw=e shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) up: screen=e raw=e shown=chip+bar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) tap: screen=a raw=a shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) long: screen=a raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) left: screen=A raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) right: screen=C raw=c shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) up: screen=a raw=a shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator tap: screen=‘ raw= shown=toolbar+keys layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ‘",
            "Separator long: screen=‘ raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ‘",
            "Separator left: screen=‘ raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ‘",
            "Separator right: screen=‘ raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ‘",
            "Separator up: screen=‘ raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ‘",
            "Zhuyin(code=1) tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) left: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) right: screen= raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lan" +
                "g=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) tap: screen=a raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) long: screen=A raw=a shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) left: screen=a raw=a shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) right: screen=a raw=a shown=chip+bar+keys layout=qwerty shif" +
                "t=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) up: screen=a raw=a shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lan" +
                "g=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space tap: screen=  raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=commitText  ",
            "Space long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 21",
            "Space right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=key 22",
            "Space up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup" +
                "= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Delete long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup= pa" +
                "nelText=工具,最近使用,表情,颜文字 edits=",
            "Delete right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Delete up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Enter tap: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter long: screen= raw= shown=panel layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Enter left: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter right: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter up: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Shift tap: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=0 popup" +
                "= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift long: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=0 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift left: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=0 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift right: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift up: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=0 popup=" +
                " panelText=工具,最近使用,表情,颜文字 edits=",
            "Language tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup=中文,日文,英文,其他输入法 panelText=工具,最近使用,表情,颜文字 edits=",
            "Language left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols tap: screen= raw= shown=panel layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols long: screen= raw= shown=panel layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols left: screen= raw= shown=panel layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols right: screen= raw= shown=panel layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols up: screen= raw= shown=panel layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val COMPOSING = listOf(
            "Letter(char=n) tap: screen=nin raw=nin shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) long: screen=你N raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你N",
            "Letter(char=n) left: screen=nin raw=nin shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) right: screen=nin raw=nin shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) up: screen=nin raw=nin shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) tap: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) long: screen=ni raw=ni shown=panel layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) left: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) right: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) up: screen=你1 raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你1",
            "Digit(digit=2) tap: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) left: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) right: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) up: screen=你2 raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你2",
            "Punctuation(ascii=,) tap: screen=你， raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你，",
            "Punctuation(ascii=,) long: screen=你， raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你，",
            "Punctuation(ascii=,) left: screen=你， raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你，",
            "Punctuation(ascii=,) right: screen=你， raw= shown=toolbar+keys layout=qwerty shif" +
                "t=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你，",
            "Punctuation(ascii=,) up: screen=你， raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你，",
            "Punctuation(ascii=.) tap: screen=你。 raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你。",
            "Punctuation(ascii=.) long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Punctuation(ascii=.) left: screen=你。 raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你。",
            "Punctuation(ascii=.) right: screen=你。 raw= shown=toolbar+keys layout=qwerty shif" +
                "t=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你。",
            "Punctuation(ascii=.) up: screen=你。 raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你。",
            "Punctuation(ascii=?) tap: screen=你？ raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你？",
            "Punctuation(ascii=?) long: screen=你？ raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你？",
            "Punctuation(ascii=?) left: screen=你？ raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你？",
            "Punctuation(ascii=?) right: screen=你？ raw= shown=toolbar+keys layout=qwerty shif" +
                "t=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你？",
            "Punctuation(ascii=?) up: screen=你？ raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你？",
            "Literal(text=@) tap: screen=你@ raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你@",
            "Literal(text=@) long: screen=你@ raw= shown=toolbar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你@",
            "Literal(text=@) left: screen=你@ raw= shown=toolbar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你@",
            "Literal(text=@) right: screen=你@ raw= shown=toolbar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你@",
            "Literal(text=@) up: screen=你@ raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 你@",
            "Code(char=e) tap: screen=nie raw=nie shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) long: screen=nie raw=nie shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) left: screen=nie raw=nie shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) right: screen=nie raw=nie shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) up: screen=nie raw=nie shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) tap: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty sh" +
                "ift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) long: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty s" +
                "hift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) left: screen=niA raw=nia shown=chip+bar+keys layout=qwerty sh" +
                "ift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) right: screen=niC raw=nic shown=chip+bar+keys layout=qwerty s" +
                "hift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) up: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty shi" +
                "ft=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator tap: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator long: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator left: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator right: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator up: screen=ni' raw=ni' shown=chip+bar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) tap: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) left: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) right: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) up: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) tap: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty s" +
                "hift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) long: screen=niA raw=nia shown=chip+bar+keys layout=qwerty s" +
                "hift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) left: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty " +
                "shift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) right: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty" +
                " shift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) up: screen=ni'a raw=nia shown=chip+bar+keys layout=qwerty sh" +
                "ift=false lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters tap: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters left: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters right: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters up: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false l" +
                "ang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space tap: screen=你 raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=commitText 你",
            "Space long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space left: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space right: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space up: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete tap: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete right: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete up: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Enter tap: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup= panel" +
                "Text=工具,最近使用,表情,颜文字 edits=commitText ni",
            "Enter long: screen=ni raw=ni shown=panel layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Enter left: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup= pane" +
                "lText=工具,最近使用,表情,颜文字 edits=commitText ni",
            "Enter right: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup= pan" +
                "elText=工具,最近使用,表情,颜文字 edits=commitText ni",
            "Enter up: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=0 popup= panelT" +
                "ext=工具,最近使用,表情,颜文字 edits=commitText ni",
            "Shift tap: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=true lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=true lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift left: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=true lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift right: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=true lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift up: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=true lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language tap: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=1" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language long: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false la" +
                "ng=0 popup=中文,日文,英文,其他输入法 panelText=工具,最近使用,表情,颜文字 edits=",
            "Language left: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "1 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language right: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=1 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language up: screen=ni raw= shown=toolbar+keys layout=qwerty shift=false lang=1 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols tap: screen=ni raw=ni shown=panel layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols long: screen=ni raw=ni shown=panel layout=qwerty shift=false lan" +
                "g=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols left: screen=ni raw=ni shown=panel layout=qwerty shift=false lan" +
                "g=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols right: screen=ni raw=ni shown=panel layout=qwerty shift=false la" +
                "ng=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols up: screen=ni raw=ni shown=panel layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val JAPANESE = listOf(
            "Letter(char=n) tap: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) long: screen=N raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText N",
            "Letter(char=n) left: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=fals" +
                "e lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) right: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=fal" +
                "se lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Letter(char=n) up: screen=n raw=n shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) tap: screen=、 raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Digit(digit=1) long: screen= raw= shown=panel layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=1) left: screen=、 raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Digit(digit=1) right: screen=、 raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Digit(digit=1) up: screen=1 raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 1",
            "Digit(digit=2) tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) left: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) right: screen= raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Digit(digit=2) up: screen=2 raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 2",
            "Punctuation(ascii=,) tap: screen=、 raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Punctuation(ascii=,) long: screen=、 raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Punctuation(ascii=,) left: screen=、 raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Punctuation(ascii=,) right: screen=、 raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Punctuation(ascii=,) up: screen=、 raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 、",
            "Punctuation(ascii=.) tap: screen=。 raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Punctuation(ascii=.) left: screen=。 raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) right: screen=。 raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=.) up: screen=。 raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText 。",
            "Punctuation(ascii=?) tap: screen=？ raw= shown=toolbar+keys layout=qwerty shift=f" +
                "alse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) long: screen=？ raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) left: screen=？ raw= shown=toolbar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) right: screen=？ raw= shown=toolbar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Punctuation(ascii=?) up: screen=？ raw= shown=toolbar+keys layout=qwerty shift=fa" +
                "lse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText ？",
            "Literal(text=@) tap: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) long: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) left: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) right: screen=@ raw= shown=toolbar+keys layout=qwerty shift=fals" +
                "e lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Literal(text=@) up: screen=@ raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText @",
            "Code(char=e) tap: screen=え raw=e shown=chip+bar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) long: screen=え raw=e shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) left: screen=え raw=e shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) right: screen=え raw=e shown=chip+bar+keys layout=qwerty shift=false" +
                " lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Code(char=e) up: screen=え raw=e shown=chip+bar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) tap: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) long: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) left: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) right: screen=C raw=c shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Group(letters=abc) up: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=fa" +
                "lse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Separator tap: screen=' raw= shown=toolbar+keys layout=qwerty shift=false lang=2" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=commitText '",
            "Separator long: screen=' raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText '",
            "Separator left: screen=' raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText '",
            "Separator right: screen=' raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=2 popup= panelText=工具,最近使用,表情,颜文字 edits=commitText '",
            "Separator up: screen=' raw= shown=toolbar+keys layout=qwerty shift=false lang=2 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=commitText '",
            "Zhuyin(code=1) tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false la" +
                "ng=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) long: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) left: screen= raw= shown=toolbar+keys layout=qwerty shift=false l" +
                "ang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) right: screen= raw= shown=toolbar+keys layout=qwerty shift=false " +
                "lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Zhuyin(code=1) up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lan" +
                "g=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) tap: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=" +
                "false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) long: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) left: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift" +
                "=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) right: screen=あ raw=a shown=chip+bar+keys layout=qwerty shif" +
                "t=false lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Kana(tap=a, held=A) up: screen=あ raw=a shown=chip+bar+keys layout=qwerty shift=f" +
                "alse lang=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang" +
                "=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lan" +
                "g=2 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "ModeLetters up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Space tap: screen=  raw= shown=toolbar+keys layout=qwerty shift=false lang=2 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=commitText  ",
            "Space long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 popup= pan" +
                "elText=工具,最近使用,表情,颜文字 edits=",
            "Space left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 21",
            "Space right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=key 22",
            "Space up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 popup" +
                "= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Delete long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Delete left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 popup= pa" +
                "nelText=工具,最近使用,表情,颜文字 edits=",
            "Delete right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Delete up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=key 67",
            "Enter tap: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=2 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter long: screen= raw= shown=panel layout=qwerty shift=false lang=2 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Enter left: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=2 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter right: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=2 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Enter up: screen=\\n raw= shown=toolbar+keys layout=qwerty shift=false lang=2 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=key 66",
            "Shift tap: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=2 popup" +
                "= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift long: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=2 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift left: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=2 popu" +
                "p= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift right: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=2 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "Shift up: screen= raw= shown=toolbar+keys layout=qwerty shift=true lang=2 popup=" +
                " panelText=工具,最近使用,表情,颜文字 edits=",
            "Language tap: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language long: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=2 " +
                "popup=中文,日文,英文,其他输入法 panelText=工具,最近使用,表情,颜文字 edits=",
            "Language left: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language right: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Language up: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=1 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols tap: screen= raw= shown=panel layout=qwerty shift=false lang=2 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols long: screen= raw= shown=panel layout=qwerty shift=false lang=2 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols left: screen= raw= shown=panel layout=qwerty shift=false lang=2 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols right: screen= raw= shown=panel layout=qwerty shift=false lang=2" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "Symbols up: screen= raw= shown=panel layout=qwerty shift=false lang=2 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val LIFE_COMPOSING = listOf(
            "opened: screen=ni raw=ni shown=chip+bar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "finish view: screen=ni raw= shown=chip+bar+keys layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view restarting: screen=ni raw= shown=toolbar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view: screen=nini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start input: screen=ninini raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "trim memory: screen=nininini raw=ni shown=chip+bar+keys layout=qwerty shift=false " +
                "lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "configuration: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "selection moved: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "finish input: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "rebuild view: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val LIFE_MENU = listOf(
            "opened: screen= raw= shown=panel layout=qwerty shift=false lang=0 popup=" +
                " panelText=工具,剪贴板,表情,符号 edits=",
            "finish view: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,剪贴板,表情,符号 edits=",
            "start view restarting: screen= raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,剪贴板,表情,符号 edits=",
            "start view: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,剪贴板,表情,符号 edits=",
            "start input: screen= raw= shown=panel layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,剪贴板,表情,符号 edits=",
            "trim memory: screen= raw= shown=panel layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,剪贴板,表情,符号 edits=",
            "configuration: screen= raw= shown=panel layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,剪贴板,表情,符号 edits=",
            "selection moved: screen= raw= shown=panel layout=qwerty shift=false lang" +
                "=0 popup= panelText=工具,剪贴板,表情,符号 edits=",
            "finish input: screen= raw= shown=panel layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,剪贴板,表情,符号 edits=",
            "rebuild view: screen= raw= shown=panel layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val LIFE_PANEL = listOf(
            "opened: screen= raw= shown=panel layout=qwerty shift=false lang=0 popup=" +
                " panelText=工具,最近使用,表情,颜文字 edits=",
            "finish view: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view restarting: screen= raw= shown=toolbar+keys layout=qwerty shift=false" +
                " lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "start input: screen= raw= shown=panel layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "trim memory: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "configuration: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "selection moved: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "finish input: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "rebuild view: screen= raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val LIFE_EXPANDED = listOf(
            "opened: screen=ni raw=ni shown=chip+expanded layout=qwerty shift=false lang=0 popup= pa" +
                "nelText=工具,最近使用,表情,颜文字 edits=",
            "finish view: screen=ni raw= shown=chip+bar+keys layout=qwerty shift=false lang=0" +
                " popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view restarting: screen=ni raw= shown=toolbar+keys layout=qwerty shift=fal" +
                "se lang=0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start view: screen=nini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 p" +
                "opup= panelText=工具,最近使用,表情,颜文字 edits=",
            "start input: screen=ninini raw= shown=toolbar+keys layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "trim memory: screen=nininini raw=ni shown=chip+expanded layout=qwerty shift=false lang=" +
                "0 popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "configuration: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 po" +
                "pup= panelText=工具,最近使用,表情,颜文字 edits=",
            "selection moved: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 " +
                "popup= panelText=工具,最近使用,表情,颜文字 edits=",
            "finish input: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits=",
            "rebuild view: screen=nininini raw= shown=toolbar+keys layout=qwerty shift=false lang=0 pop" +
                "up= panelText=工具,最近使用,表情,颜文字 edits="
        )
        val AFTER_DESTROY = listOf(
            "start input: ok edits=",
            "start view: ok edits=",
            "letter: ok edits=",
            "language: ok edits=",
            "selection: ok edits=",
            "backspace: ok edits=",
            "expand: ok edits=",
            "candidate: ok edits=",
            "close: ok edits=",
            "trim memory: ok edits=",
            "finish view: ok edits=",
            "finish input: ok edits=",
            "destroy: IllegalStateException edits="
        )
    }
}
