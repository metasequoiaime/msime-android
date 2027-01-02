/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.CursorStride
import app.msime.android.keyboard.EraseStops
import app.msime.android.keyboard.ExpandedCandidateView
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.Landing
import app.msime.android.panels.PanelTab
import app.msime.android.panels.ToolbarTool
import app.msime.android.settings.HomeHints
import java.util.Locale

class KeyDispatch(
    private val service: InputMethodService,
    private val engine: () -> MsimeEngine?,
    private val load: () -> EngineLoad,
    private val input: InputController,
    private val hardware: HardwareInput,
    private val languages: LanguageState,
    private val features: KeyboardFeatures,
    private val panels: PanelHost,
    private val quickModes: QuickModes,
    private val chrome: KeyboardChrome,
    private val longPress: CandidateLongPress,
    private val preferences: SettingsApplication,
    private val screen: KeyboardScreen,
    private val recovery: ClearRecovery
) : KeyboardView.Listener,
    CandidateView.Listener,
    ExpandedCandidateView.Listener {
    private val menus = KeyMenus({ screen.popup }, { screen.keyboard })
    private val hints by lazy { HomeHints(service) }

    private var holdingSpace = false
    private var eraser: SlideEraser? = null

    private fun ready() = load().ready

    private var landing: Landing? = null

    override fun holdWasFelt(): Boolean = holdingSpace && features.spaceHoldFelt

    override fun cursorMoved(): Boolean = input.cursorMoved

    override fun cursorStride(): CursorStride = input.cursorStride

    override fun movesCursor(): Boolean = true

    override fun holdsSpace(): Boolean = holdingSpace

    override fun onCursorPad(open: Boolean) = screen.blankReadings(open)

    override fun onLanding(landing: Landing) {
        this.landing = landing
    }

    override fun onSymbolSwiped() {
        if (engine() != null) hints.swipeHintDone()
    }

    override fun onKey(key: KeyboardLayouts.Key, action: Int) {
        val touched = landing
        landing = null
        if (engine() == null) return
        val pressed = key.action
        if (pressed is KeyAction.Tool) return useTool(pressed.tool)
        var gesture = action
        val held = action == KeyboardLayouts.ACTION_LONG_PRESS && pressed !is KeyAction.Kana
        if (held) holdingSpace = false
        if (!ready() && pressed != KeyAction.Language) {
            if (held) gesture = KeyboardLayouts.ACTION_TAP
            if (pressed == KeyAction.ModeLetters) return screen.showLetters()
            if (pressed == KeyAction.NumberPage) return screen.showNumberPage()
            if (pressed == KeyAction.NumberGrid) return screen.showNumberGrid()
            if (screen.fieldKeypad.layout() != null && input.typedWithoutEngine(pressed, gesture)) return
            if (!load().holds(key, gesture)) input.typedWithoutEngine(pressed, gesture)
            screen.update()
            return
        }
        hardware.softKey()
        val ownHold = if (held) holdFunction(key) else null
        if (held && ownHold == null) gesture = KeyboardLayouts.ACTION_TAP
        input.keyDown(pressed, gesture)
        if (!leavesUndo(pressed)) recovery.take()
        features.softKey()
        if (ownHold != null) {
            holdingSpace = pressed == KeyAction.Space
            return ownHold()
        }
        when (pressed) {
            is KeyAction.Letter -> quickModes.swipedCode(key, gesture)?.let(input::code)
                ?: input.letter(pressed.char, touched)

            is KeyAction.Digit -> input.digit(pressed.digit, gesture, touched)

            is KeyAction.Punctuation -> input.punctuation(pressed.ascii)

            is KeyAction.Grid -> input.grid(pressed, gesture, touched)

            is KeyAction.Zhuyin -> input.zhuyin(pressed.code)

            is KeyAction.Kana -> input.kana(pressed, gesture)

            is KeyAction.Literal -> input.literal(pressed.text)

            is KeyAction.Swiped -> input.swiped(pressed, quickModes.swipedCode(pressed.key, pressed.gesture))

            is KeyAction.Code -> input.code(pressed.char)

            is KeyAction.Direct -> input.commit(pressed.char.toString())

            is KeyAction.Tool -> Unit

            KeyAction.ModeLetters -> screen.showLetters()

            KeyAction.Space ->
                when (gesture) {
                    KeyboardLayouts.ACTION_TAP -> input.space()
                    else -> if (!features.hearingSpace) input.swipeSpace(gesture)
                }

            KeyAction.Delete -> input.delete(gesture)

            KeyAction.Enter -> input.enter()

            KeyAction.Shift -> input.toggleShift()

            KeyAction.Language -> toggleLanguage(languages::tapLanguageKey)

            KeyAction.Symbols -> screen.openPanel(PanelTab.SYMBOL)

            KeyAction.NumberPage -> screen.showNumberPage()

            KeyAction.NumberGrid -> screen.showNumberGrid()

            KeyAction.SymbolLock -> screen.toggleSymbolLock()

            KeyAction.Retype -> if (!input.retype()) screen.openPanel(PanelTab.EMOJI)

            KeyAction.PanelSearch -> Unit
        }
        if (action == KeyboardLayouts.ACTION_TAP && screen.numberPage.leavesAfter(pressed)) screen.leaveSymbols()
        input.followShift()
    }

    private fun useTool(tool: ToolbarTool) {
        hardware.softKey()
        features.softKey()
        screen.useTool(tool)
    }

    private fun leavesUndo(pressed: KeyAction): Boolean = when (pressed) {
        KeyAction.Shift -> true
        KeyAction.Delete -> nothingToDelete()
        else -> false
    }

    private fun nothingToDelete(): Boolean =
        recovery.offered != null && engine()?.composing() == false && !input.canClear(false)

    override fun onRepeat(key: KeyboardLayouts.Key): Boolean {
        val composed = engine()?.composing() == true
        onKey(key, KeyboardLayouts.ACTION_TAP)
        return !composed || engine()?.composing() == true
    }

    override fun spellingHeld(): Boolean = engine()?.composing() == true

    override fun canClear(spellingOnly: Boolean): Boolean = engine() != null && ready() && input.canClear(spellingOnly)

    override fun eraseBegins(): EraseStops? {
        if (engine() == null || !ready()) return null
        hardware.softKey()
        val begun = input.eraser() ?: return null
        eraser = begun
        features.softKey()
        return begun.stops
    }

    override fun eraseTo(count: Int): Boolean {
        if (eraser?.eraseTo(count) != true) return false
        if (count > 0) recovery.take()
        return true
    }

    override fun eraseEnds(cancelled: Boolean) {
        val ending = eraser ?: return
        eraser = null
        val restored = ending.finish(cancelled)
        if (ending.here) input.erased(restored)
    }

    override fun onClear(spellingOnly: Boolean): Boolean {
        if (engine() == null || !ready()) return false
        val earlier = recovery.offered
        hardware.softKey()
        features.softKey()
        val wiped = input.clear(spellingOnly) ?: return false
        screen.followExpanded()
        recovery.cleared(wiped, earlier)
        return true
    }

    override fun onClearArmed(armed: Boolean) {
        if (!armed) return input.forgetReadAhead()
        if (engine() != null && ready()) input.readAheadOfClear()
    }

    override fun recoverOffered(): Boolean = recovery.offered != null

    override fun canRecover(): Boolean = engine() != null && ready() && recovery.offered?.let(input::canRecover) == true

    override fun onRecover() {
        if (engine() == null || !ready()) return
        val cleared = recovery.offered ?: return
        hardware.softKey()
        val recovered = input.recover(cleared) ?: return
        val unconfirmed = recovered.unconfirmed
        if (unconfirmed == null) recovery.take() else recovery.confirm { input.arrived(unconfirmed) }
        features.softKey()
        screen.followExpanded()
    }

    override fun onTalk() = features.talk()

    override fun canCancelHold(): Boolean = holdingSpace && features.hearingSpace

    override fun onHoldReleased(key: KeyboardLayouts.Key, cancelled: Boolean): Boolean {
        if (key.action != KeyAction.Space || !holdingSpace) return true
        holdingSpace = false
        return features.releaseSpace(cancelled)
    }

    override fun onHeightChanged() {
        screen.root?.post { service.updateInputViewShown() }
    }

    override fun onCandidateSelected(indexInAll: Int) {
        if (!ready()) return
        panels.surface.custom?.let {
            it.picked(indexInAll)
            screen.update()
            return
        }
        if (features.picked(indexInAll)) return
        input.select(indexInAll)
        screen.followExpanded()
    }

    override fun onCandidateLongPress(indexInAll: Int, text: String, rawX: Float, rawY: Float) {
        if (panels.surface.custom != null || !ready()) return
        longPress.show(indexInAll, text, Math.round(rawX), Math.round(rawY))
    }

    override fun onExpand() = screen.expand()

    override fun onBackspace() {
        if (!nothingToDelete()) recovery.take()
        features.softKey()
        if (panels.backspace()) return
        input.delete(KeyboardLayouts.ACTION_TAP)
        screen.followExpanded()
    }

    override fun onClose() = screen.close()

    fun keyDown(keyCode: Int, event: KeyEvent?): Boolean? {
        event?.let(input::hardwareKey)
        if (event != null && (panels.key(event) || features.key(event))) return hardware.claimedElsewhere()
        val back = keyCode == KeyEvent.KEYCODE_BACK
        val closedMenu = screen.picker.dismiss() || screen.popup?.dismissMenu() == true
        val closedLayer = closedMenu || chrome.toolbar.closeEditor() || chrome.adjust.cancel()
        if (back && (closedLayer || hardware.dismissLayer())) return true
        return if (event != null && hardware.keyDown(event)) true else null
    }

    fun keyUp(event: KeyEvent?): Boolean = event != null && (features.keyUp(event) || hardware.keyUp(event))

    fun toolbarShortcut(action: String) {
        if (action != "lang") return chrome.tools.shortcut(action)
        toggleLanguage()
        service.toast(service.getString(modeName(languages.mode)))
    }

    fun keyboardRestarting() {
        if (engine() != null) input.leaveForSwitch()
    }

    fun hardwareLanguageChanged() {
        input.leaveForSwitch()
        preferences.applyMode()
        screen.applyKeyboardLayout()
        screen.update()
    }

    private fun languageMenu() = languageMenu(
        service,
        { if (!languages.shows(it)) toggleLanguage { languages.choose(it) } },
        screen.picker::show
    )

    private fun holdFunction(key: KeyboardLayouts.Key): (() -> Unit)? = when (val pressed = key.action) {
        KeyAction.Space -> features::holdSpace
        KeyAction.Punctuation('.') -> ({})
        KeyAction.Enter -> ({ screen.openPanel(PanelTab.EMOJI) })
        KeyAction.Language -> ({ menus.languages(languageMenu()) })
        KeyAction.Digit('1') -> ({ screen.openPanel(PanelTab.SYMBOL) })
        is KeyAction.Letter -> ({ input.literal(pressed.char.toString().uppercase(Locale.getDefault())) })
        KeyAction.Delete, KeyAction.Retype -> ({})
        else -> null
    }

    private fun toggleLanguage(change: () -> Int = languages::toggle) {
        input.disarm()
        input.leaveForSwitch()
        change()
        preferences.applyMode()
        screen.applyKeyboardLayout()
        screen.update()
    }
}
