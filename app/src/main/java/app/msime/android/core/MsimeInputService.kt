/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 * Shell interaction model (popup menus, expanded candidates, picker,
 * clipboard window, key feedbacks) adapted from fcitx5-android; see NOTICE.md.
 */
package app.msime.android.core

import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import app.msime.android.R
import app.msime.android.data.AppModeRepository
import app.msime.android.data.ClipboardCapture
import app.msime.android.ime.CandidateLongPress
import app.msime.android.ime.ClearRecovery
import app.msime.android.ime.ClipOffer
import app.msime.android.ime.ClipboardController
import app.msime.android.ime.ClipboardLockFollower
import app.msime.android.ime.ConsentHint
import app.msime.android.ime.EditorGateway
import app.msime.android.ime.EngineConfigurator
import app.msime.android.ime.EngineLoad
import app.msime.android.ime.EngineStartup
import app.msime.android.ime.HardwareInput
import app.msime.android.ime.InputController
import app.msime.android.ime.InputPanelActions
import app.msime.android.ime.JapaneseSupport
import app.msime.android.ime.KeyDispatch
import app.msime.android.ime.KeyboardChrome
import app.msime.android.ime.KeyboardFeatures
import app.msime.android.ime.KeyboardScreen
import app.msime.android.ime.KeyboardSwitcher
import app.msime.android.ime.LanguageState
import app.msime.android.ime.OnlineSuggestions
import app.msime.android.ime.PanelHost
import app.msime.android.ime.QuickModes
import app.msime.android.ime.ServiceHardwareSurface
import app.msime.android.ime.ServiceRecords
import app.msime.android.ime.SettingsApplication
import app.msime.android.ime.StateDump
import app.msime.android.ime.TranslateBox
import app.msime.android.ime.TranslateBoxHost
import app.msime.android.ime.TranslationFeature
import app.msime.android.ime.UnifiedPanelController
import app.msime.android.ime.VoiceHost
import app.msime.android.ime.WindowInsetsRules
import app.msime.android.ime.WubiTableHint
import app.msime.android.ime.clipboardHistory
import app.msime.android.ime.clipboardPanel
import app.msime.android.ime.handwritingFeature
import app.msime.android.ime.install
import app.msime.android.ime.nextWords
import app.msime.android.ime.rememberRecent
import app.msime.android.ime.toast
import app.msime.android.ime.unifiedPanel
import app.msime.android.input.InputFeedbacks
import app.msime.android.privacy.DeviceLock
import app.msime.android.privacy.PrivacyGate
import app.msime.android.privacy.isPasswordField
import app.msime.android.settings.SettingsStore

open class MsimeInputService : app.msime.android.ime.FullScreenInputService() {

    private var engine: MsimeEngine? = null
    private val liveEngine: MsimeEngine
        get() = engine!!

    private lateinit var load: EngineLoad

    private lateinit var settings: SettingsStore
    private lateinit var configurator: EngineConfigurator
    private lateinit var languages: LanguageState
    private lateinit var records: ServiceRecords
    private lateinit var input: InputController
    private lateinit var hardware: HardwareInput
    private lateinit var chrome: KeyboardChrome
    private lateinit var japanese: JapaneseSupport
    private lateinit var capture: ClipboardCapture
    private lateinit var unified: UnifiedPanelController
    private lateinit var clips: ClipboardController
    private lateinit var screen: KeyboardScreen
    private lateinit var preferences: SettingsApplication
    private lateinit var keys: KeyDispatch
    private lateinit var translate: TranslateBox

    private val privacy = PrivacyGate()
    private val editor = EditorGateway({ currentInputConnection }, { currentInputEditorInfo }) { features.wrote(it) }
    private val panels = PanelHost(
        InputPanelActions({ input }, { screen.update() }, { screen.hidePanel() }, { screen.leaveSymbols() })
    )
    private val features = KeyboardFeatures()
    private val quickModes =
        QuickModes(
            { engine },
            { languages.mode },
            { screen.applyKeyboardLayout() },
            { hardware },
            { screen.close() },
            { screen.expand() },
            { rememberRecent(this, privacy, it) },
            this
        )
    private val handler = Handler(Looper.getMainLooper())

    private val switcher by lazy {
        KeyboardSwitcher(this, settings, languages, panels, { input }, { hardware }, { preferences }, { screen })
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        panels.register(handwritingFeature(this, editor, settings) { liveEngine })
        configurator = EngineConfigurator(this, settings, { input.leaveForSwitch() }) { screen.update() }
        languages = LanguageState(settings, AppModeRepository.of(this)).apply { adoptLegacyChoice() }
        records = ServiceRecords(this, settings, privacy).also { it.started() }
        features.add(records, ConsentHint(this))
        val lock = DeviceLock(this)
        features.add(ClipOffer(this, privacy, lock, settings::clipboardOfferEnabled) { input.paste(it) })
        val recovery = ClearRecovery(privacy::sensitive, editor::cursor, handler) {
            toast(getString(R.string.clear_all_incomplete))
        }
        features.add(recovery)
        features.add(configurator)
        features.add(WubiTableHint(this) { configurator.missingWubiTable })
        screen = KeyboardScreen(
            this,
            settings,
            { engine },
            { load },
            languages,
            editor,
            panels,
            features,
            quickModes,
            { input },
            { chrome },
            { japanese },
            { unified },
            { clips },
            { switcher },
            { translate }
        )
        input = InputController({ liveEngine }, editor, languages, settings, records, privacy, screen)
        features.add(OnlineSuggestions(this, { liveEngine }, privacy, settings, screen::update) { languages.mode })
        features.add(nextWords(this, { liveEngine }, editor, privacy, settings, { languages.mode }, input::commit))
        features.add(input, input.gridKeyboard)
        features.add(input.singleCharacterToggle)
        features.add(quickModes, screen.fieldKeypad)
        features.add(screen.numberPage)
        hardware = HardwareInput({ engine }, editor, languages, settings, input, hardwareSurface)
        chrome = KeyboardChrome(settings, { liveEngine }, screen) { panels.softKeys }
        japanese =
            JapaneseSupport(this, settings, {
                engine
            }, { languages.mode }, ::toast, screen::update, screen.preeditCaret::place)
                .also(features::add)
        load = EngineLoad(EngineStartup(this, settings, japanese), this, records, privacy, ::loaded)
        val clipboard = clipboardHistory(this, settings)
        InputFeedbacks.init(this)
        val voice = VoiceHost(this, editor, { engine.takeIf { load.ready } }, screen::hidePanel).also(features::add)
        engine = MsimeEngine()
        val translation =
            TranslationFeature(this, settings, privacy, input, { languages.mode }, screen::update) { liveEngine }
        features.add(translation)
        val app = EditorGateway({ currentInputConnection }, { currentInputEditorInfo })
        val boxed = TranslateBoxHost({ input }, languages, screen, { preferences }, recovery, voice, features)
        translate = TranslateBox(this, settings, privacy, editor, app, boxed).also(features::add)
        val editing = CandidateLongPress.Editing(
            { liveEngine },
            screen::update
        )
        val longPress = CandidateLongPress(this, { screen.popup }, privacy, translation, editing)
        capture = ClipboardCapture(this, clipboard, settings, privacy::permit)
        val themed = { screen.themed ?: this }
        unified = unifiedPanel(this, themed, privacy, languages, { screen }) { liveEngine }
        clips = clipboardPanel(this, themed, { screen.popup }, settings, privacy, lock, clipboard) { liveEngine }
        features.add(ClipboardLockFollower(clips))
        panels.register(unified)
        unified.search?.let(panels::register)
        panels.register(clips)
        preferences = SettingsApplication(
            this,
            settings,
            configurator,
            privacy,
            clipboard,
            languages,
            { engine },
            screen
        ).also { features.closing(it::release) }
        keys = KeyDispatch(
            this,
            { engine },
            { load },
            input,
            hardware,
            languages,
            features,
            panels,
            quickModes,
            chrome,
            longPress,
            preferences,
            screen,
            recovery
        )
        capture.start { handler.post { clips.changed() } }
        engine?.let(load::start)
    }

    private fun loaded(first: Boolean) = handler.post {
        val target = engine ?: return@post
        load.show(first, target.composing(), preferences, screen, keys, { toast(getString(it.notice)) }) {
            features.install(this, target, editor, privacy, panels, hardware, screen::update)
        }
    }

    override fun onDestroy() {
        capture.stop()
        super.onDestroy()
        records.stopped()
        engine?.apply {
            if (load.ready) saveUserDictionary()
            close()
        }
        engine = null
        load.stopped()
        features.destroyed()
    }

    override fun onCreateInputView(): View = screen.build(keys)

    override fun onEvaluateFullscreenMode(): Boolean = false

    public override fun dump(fd: java.io.FileDescriptor, fout: java.io.PrintWriter, args: Array<out String>?) =
        super.dump(fd, fout, args).also { StateDump(applicationInfo, privacy, screen.root).write(fout) }

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        screen.computeInsets(outInsets)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        screen.abandonTouchesExceptTyping()
        InputFeedbacks.syncSystemPrefs(this)
        WindowInsetsRules.prepareForTyping(window?.window, screen.root)
        if (!hardwareSurface.keepingComposition) {
            engine?.takeUnless { editor.ownField }?.let { input.startOver(restarting) }
            if (load.ready && !(editor.ownField && liveEngine.composing())) preferences.apply()
        }
        screen.hidePanel()
        screen.closeExpanded()
        screen.popup?.dismissAll()
        screen.applyKeyboardLayout()
        screen.update()
        features.inputViewStarted()
        engine?.let(load::retry)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (finishingInput) screen.abandonTouchesExceptTyping() else screen.abandonTouches()
        if (load.ready) engine?.saveUserDictionary()
        screen.hidePanel()
        if (!finishingInput) translate.hidden()
        features.inputViewFinished()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        screen.abandonTouches()
        super.onWindowHidden()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        features.trimMemory()
        if (panels.surface.custom != null) screen.hidePanel()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        screen.abandonTouchesExceptTyping()
        editor.forgetReadAhead()
        features.inputStarted(attribute, restarting)
        val inputType = attribute?.inputType ?: 0
        privacy.onEditor(inputType, attribute?.imeOptions ?: 0)
        preferences.applyEditor(editor.inputType)
        records.editorOpened(settings)
        input.disarm()
        languages.enter(isPasswordField(inputType), restarting, privacy.permit(), attribute?.packageName)
        if (!hardwareSurface.keepingComposition && !editor.ownField) {
            hardware.start(attribute?.packageName)
            engine?.let { input.startOver(restarting) }
        }
        preferences.applyMode()
        screen.update()
    }

    override fun onConfigurationChanged(newConfig: Configuration) =
        hardwareSurface.configurationChanged(newConfig) { super.onConfigurationChanged(newConfig) }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean =
        super.onShowInputRequested(flags, configChange) || hardwareSurface.keyboardAttached

    override fun onFinishInput() {
        privacy.onEditorFinished()
        super.onFinishInput()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        editor.forgetReadAhead()
        if (translate.appMoved(newSelStart, newSelEnd, candidatesEnd)) return
        features.selectionChanged(newSelStart, newSelEnd, candidatesStart, candidatesEnd)
    }

    override fun onEvaluateInputViewShown(): Boolean {
        panels.softKeys = super.onEvaluateInputViewShown()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean =
        keys.keyDown(keyCode, event) ?: translate.unclaimed(event) ?: super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean = keys.keyUp(event) || super.onKeyUp(keyCode, event)

    private val hardwareSurface by lazy {
        ServiceHardwareSurface(
            this,
            panels,
            { load.ready },
            { screen.candidates },
            { screen.expanded },
            { screen.update() },
            { screen.close() },
            { keys },
            ::toast
        )
    }
}
