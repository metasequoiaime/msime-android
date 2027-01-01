/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.msime.android.R
import app.msime.android.engine.PanelFind
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SearchKeyboardRows
import app.msime.android.keyboard.searchLayout
import app.msime.android.panels.KeyboardPanel
import app.msime.android.panels.PanelSearchPage
import app.msime.android.panels.PanelSearchPage.Item
import app.msime.android.panels.PanelSearchPage.Shortcut
import app.msime.android.panels.PanelSearchView
import app.msime.android.panels.PanelTab

private val SEARCHED = listOf(PanelTab.EMOJI, PanelTab.KAOMOJI, PanelTab.SYMBOL)

class PanelSearch(
    private val environment: Environment,
    private val contents: PanelContents,
    private val remember: (PanelTab, String) -> Unit
) : KeyboardPanel,
    KeyboardView.Listener,
    PanelSearchView.Listener {
    interface Environment {
        val context: Context

        val popup: KeyPopup? get() = null

        val keys: KeyboardView? get() = null

        val takesSemicolon: Boolean get() = false

        fun find(tab: PanelTab, typed: String): List<PanelFind>

        fun open(panel: KeyboardPanel)

        fun back(tab: PanelTab, locked: Boolean)
    }

    private val holder by lazy { FrameLayout(environment.context) }
    private var actions: KeyboardPanel.Actions? = null
    private var shown: PanelSearchView? = null
    private var keys: KeyboardView? = null
    private var capitals = false
    private var locked = false
    private var cursor = 0
    private var focusedBefore: View? = null

    var tab = PanelTab.EMOJI
        private set
    var typed = ""
        private set
    var page = PanelSearchPage("", "", "")
        private set

    override val title: String get() = environment.context.getString(R.string.panel_search)
    override val description: String get() = title
    override val view: View get() = holder
    override val listedInMenu = false
    override val coversTopRow = true
    override val addedHeightDp = PanelSearchView.FIELD_ROW

    fun start(tab: PanelTab, locked: Boolean) {
        this.tab = tab
        this.locked = locked
        environment.open(this)
    }

    override fun opened(actions: KeyboardPanel.Actions) {
        this.actions = actions
        val board = createKeys()
        val view = PanelSearchView(environment.context, this)
        view.attachKeys(board)
        keys = board
        shown = view
        holder.removeAllViews()
        holder.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
        show("")
        focusedBefore = environment.keys?.rootView?.findFocus()
        view.takeCursor()
    }

    override fun closed() {
        actions = null
        typed = ""
        cursor = 0
        page = PanelSearchPage("", "", "")
        shown = null
        keys = null
        capitals = false
        holder.removeAllViews()
        focusedBefore?.requestFocus()
        focusedBefore = null
    }

    private fun createKeys() = KeyboardView(environment.context).apply {
        setLayout(searchLayout(SearchKeyboardRows.letters(environment.takesSemicolon)))
        setLanguage(context.getString(R.string.panel_search_first), "")
        spaceTellsWhatItPicks = true
        environment.keys?.height?.takeIf { it > 0 }?.let { draggedHeight = it }
        setKeyPopup(environment.popup)
        setListener(this@PanelSearch)
    }

    private fun show(text: String, at: Int = text.length) {
        typed = text
        cursor = at
        page = if (text.isEmpty()) beginning() else found(text)
        shown?.show(page, cursor)
    }

    private fun beginning(): PanelSearchPage {
        val used = contents.recent(tab).take(MOST_RECENT).map { text ->
            Item(text, environment.find(tab, text).firstOrNull { it.text == text }?.name.orEmpty())
        }
        val hints = environment.context.resources.getStringArray(hintsOf(tab))
        return blank().copy(items = used, shortcuts = hints.map { word -> Shortcut(word) { show(word) } })
    }

    private fun found(text: String): PanelSearchPage {
        val finds = find(tab, text)
        if (finds.isEmpty()) return nothing(text)
        val (akin, matching) = finds.partition { it.akin }
        return blank().copy(typed = text, items = matching.map(::item), akin = akin.map(::item), firstIsNext = true)
    }

    private fun nothing(text: String): PanelSearchPage {
        val words = environment.context
        val elsewhere = SEARCHED.filter { it != tab }.mapNotNull { other ->
            val finds = find(other, text).take(MOST_SAMPLES).ifEmpty { return@mapNotNull null }
            val label = words.getString(
                R.string.panel_search_elsewhere,
                words.getString(nameOf(other)),
                finds.joinToString(" ") { it.text }
            )
            Shortcut(label) { search(other) }
        }
        val message = if (elsewhere.isEmpty()) {
            words.getString(R.string.panel_search_none)
        } else {
            words.getString(R.string.panel_search_not_here, words.getString(nameOf(tab)))
        }
        return blank().copy(typed = text, message = message, shortcuts = elsewhere)
    }

    private fun blank() = PanelSearchPage(
        "",
        environment.context.getString(
            if (tab ==
                PanelTab.SYMBOL
            ) {
                R.string.panel_search_draw
            } else {
                R.string.panel_search_type
            }
        ),
        environment.context.getString(nameOf(tab))
    )

    private fun item(find: PanelFind) = Item(find.text, find.name)

    private fun find(tab: PanelTab, text: String): List<PanelFind> {
        val finds = environment.find(tab, text)
        val drawable = contents.shown(finds.map { it.text }).toSet()
        return finds.filter { it.text in drawable }
    }

    private fun search(next: PanelTab) {
        tab = next
        show(typed, cursor)
    }

    override fun onBack() = environment.back(tab, locked)

    override fun onClear() = show("")

    override fun onEdited(text: String, at: Int) {
        if (shown == null || at < 0) return
        if (text == typed) {
            cursor = at
            return
        }
        val kept = text.take(LONGEST).lowercase()
        show(kept, at.coerceAtMost(kept.length))
    }

    private fun moveCursor(at: Int) {
        shown?.moveCursor(at.coerceIn(0, typed.length))
    }

    override fun onNextScope() = search(SEARCHED[(SEARCHED.indexOf(tab) + 1) % SEARCHED.size])

    override fun onPick(text: String) {
        actions?.commit(text) ?: return
        remember(tab, text)
    }

    private fun pickFirst() {
        if (typed.isNotEmpty()) page.items.firstOrNull()?.let { onPick(it.text) }
    }

    override fun backspace(): Boolean {
        when {
            typed.isEmpty() -> onBack()
            cursor > 0 -> show(typed.removeRange(cursor - 1, cursor), cursor - 1)
        }
        return true
    }

    private fun type(text: String) {
        if (typed.length + text.length > LONGEST) return
        show(typed.replaceRange(cursor, cursor, text.lowercase()), cursor + text.length)
    }

    override fun onKey(key: KeyboardLayouts.Key, action: Int) {
        if (action == KeyboardLayouts.ACTION_LONG_PRESS) return
        when (val pressed = key.action) {
            is KeyAction.Swiped -> onKey(pressed.key, KeyboardLayouts.ACTION_TAP)
            is KeyAction.Letter -> type(pressed.char.toString())
            is KeyAction.Punctuation -> type(pressed.ascii.toString())
            is KeyAction.Literal -> type(pressed.text)
            is KeyAction.Direct -> type(pressed.char.toString())
            KeyAction.Delete -> backspace()
            KeyAction.Space, KeyAction.Enter -> if (action == KeyboardLayouts.ACTION_TAP) pickFirst()
            KeyAction.Shift -> capitalise(!capitals)
            KeyAction.NumberPage -> turnTo(SearchKeyboardRows.numbers())
            KeyAction.ModeLetters -> turnTo(SearchKeyboardRows.letters(environment.takesSemicolon))
            else -> Unit
        }
    }

    private fun capitalise(on: Boolean) {
        capitals = on
        keys?.setShiftActive(on)
    }

    private fun turnTo(rows: List<List<KeyboardLayouts.Key>>) {
        capitalise(false)
        keys?.setLayout(searchLayout(rows))
    }

    override fun cursorMoved(): Boolean = false

    override fun onRepeat(key: KeyboardLayouts.Key): Boolean {
        if (cursor == 0) return false
        backspace()
        return cursor > 0
    }

    override fun onHeightChanged() = Unit

    override fun key(event: KeyEvent): Boolean {
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
        when (event.keyCode) {
            KeyEvent.KEYCODE_ESCAPE -> onBack()

            KeyEvent.KEYCODE_DEL -> if (typed.isNotEmpty() || event.repeatCount == 0) backspace()

            KeyEvent.KEYCODE_DPAD_LEFT -> moveCursor(cursor - 1)

            KeyEvent.KEYCODE_DPAD_RIGHT -> moveCursor(cursor + 1)

            KeyEvent.KEYCODE_MOVE_HOME -> moveCursor(0)

            KeyEvent.KEYCODE_MOVE_END -> moveCursor(typed.length)

            KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_ENTER -> pickFirst()

            else -> {
                val char = event.unicodeChar.toChar()
                if (char !in '!'..'~') return false
                type(char.toString())
            }
        }
        return true
    }

    private fun nameOf(tab: PanelTab): Int = when (tab) {
        PanelTab.KAOMOJI -> R.string.panel_tab_kaomoji
        PanelTab.SYMBOL -> R.string.panel_tab_symbol
        else -> R.string.panel_tab_emoji
    }

    private fun hintsOf(tab: PanelTab): Int = when (tab) {
        PanelTab.KAOMOJI -> R.array.panel_search_kaomoji
        PanelTab.SYMBOL -> R.array.panel_search_symbols
        else -> R.array.panel_search_emoji
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val MOST_RECENT = 5
        const val MOST_SAMPLES = 3
        const val LONGEST = 32
    }
}
