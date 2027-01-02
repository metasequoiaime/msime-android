/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import app.msime.android.R
import app.msime.android.core.MenuPanel
import app.msime.android.core.MsimeEngine
import app.msime.android.dictionary.DictionaryActivity
import app.msime.android.engine.zhuyinActive
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.ExpandedCandidateView
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.PreeditChip
import app.msime.android.keyboard.ReadingColumn
import app.msime.android.keyboard.TopStripFrame
import app.msime.android.panels.KeyboardPanel
import app.msime.android.panels.PanelTab
import app.msime.android.panels.PopupLayer
import app.msime.android.panels.ToolbarTool
import app.msime.android.panels.ToolbarView
import app.msime.android.privacy.isPasswordField
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore

class KeyboardScreen(
    private val service: InputMethodService,
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine?,
    private val load: () -> EngineLoad,
    private val languages: LanguageState,
    private val editor: EditorGateway,
    private val panels: PanelHost,
    private val features: KeyboardFeatures,
    private val quickModes: QuickModes,
    private val input: () -> InputController,
    private val chrome: () -> KeyboardChrome,
    private val japanese: () -> JapaneseSupport,
    private val unified: () -> UnifiedPanelController,
    private val clips: () -> ClipboardController,
    private val switcher: () -> KeyboardSwitcher,
    private val translation: () -> TranslateBox
) : InputController.Host,
    KeyboardChrome.Host {
    var root: FrameLayout? = null
        private set
    var candidates: CandidateView? = null
        private set
    var keyboard: KeyboardView? = null
        private set
    var expanded: ExpandedCandidateView? = null
        private set
    var popup: KeyPopup? = null
        private set
    var popupOverlay: PopupLayer? = null
        private set
    private var menuPanel: MenuPanel? = null
    private var toolbar: ToolbarView? = null
    private var preeditChip: PreeditChip? = null

    var themed: ContextThemeWrapper? = null
        private set

    val fieldKeypad = FieldKeypad()

    val numberPage = NumberPage()

    var keyboardType = SettingsStore.KEYBOARD_26
        private set
    private var preeditStyle = PreeditStyle.read(settings)
    private val surfaces = SkinSurfaces()

    val preeditCaret = PreeditCaret(settings, engine, ::update)

    fun build(keys: KeyDispatch): View {
        val context = ContextThemeWrapper(service, R.style.Theme_Msime)
        themed = context
        val root = LayoutInflater.from(context).inflate(R.layout.ime_input, null) as FrameLayout
        this.root = root
        WindowInsetsRules.clearBackground(service.window?.window)
        root.post { WindowInsetsRules.clearBackground(service.window?.window) }
        preeditChip = root.findViewById(R.id.preedit_chip)
        WindowInsetsRules.keepClearOfNavigationBar(root, dp(12))
        toolbar = root.findViewById(R.id.toolbar)
        chrome().attach(root)
        val candidates: CandidateView = root.findViewById(R.id.candidate_view)
        val keyboard: KeyboardView = root.findViewById(R.id.keyboard_view)
        val container: FrameLayout = root.findViewById(R.id.panel_container)
        val expanded: ExpandedCandidateView = root.findViewById(R.id.expanded_container)
        val overlay: PopupLayer = root.findViewById(R.id.popup_overlay)
        this.candidates = candidates
        this.keyboard = keyboard
        this.expanded = expanded
        popupOverlay = overlay
        val popup = KeyPopup(overlay)
        this.popup = popup
        keyboard.setKeyPopup(popup)

        val menu = MenuPanel(context)
        menuPanel = menu
        container.addView(menu, matchParent())
        container.visibility = View.GONE
        menu.visibility = View.GONE
        menu.setOnClose {
            hidePanel()
            update()
        }
        expanded.visibility = View.GONE
        val topStrip: View = root.findViewById(R.id.top_strip)
        panels.attach(
            PanelHost.Views(topStrip, toolbar!!, candidates, preeditChip, keyboard, expanded, container, menu)
        )

        candidates.setListener(keys)
        root.findViewById<TopStripFrame>(R.id.top_strip).below = keyboard
        keyboard.setListener(keys)
        expanded.setListener(keys)
        features.attached(root)
        applyKeyboardLayout()
        surfaces.apply(root, service.window?.window)
        update()
        return root
    }

    fun computeInsets(outInsets: InputMethodService.Insets) {
        WindowInsetsRules.reportKeyboard(outInsets, root)
    }

    fun readLayoutChoice() {
        keyboardType = settings.keyboardType()
        preeditStyle = PreeditStyle.read(settings)
    }

    private var styled: Appearance? = null

    fun restyleIfChanged() {
        val shown = root ?: return restyle()
        if (appearanceOf(shown, settings) != styled) restyle()
    }

    override fun restyle() {
        keyboard?.refreshColors()
        candidates?.refreshColors()
        preeditChip?.refreshColors()
        unified().refreshColors()
        clips().refreshColors()
        menuPanel?.refreshColors()
        val expanded = expanded
        if (expanded != null) {
            expanded.setColumns(settings.expandedGridColumns())
            expanded.refreshColors()
        }
        popup?.refreshColors()
        chrome().apply()
        root?.let { surfaces.apply(it, service.window?.window) }
        styled = root?.let { appearanceOf(it, settings) }
    }

    fun showLanguage() {
        val view = keyboard ?: return
        view.showLanguage(languages.mode, spaceName(languages.mode, settings))
    }

    fun applyKeyboardLayout() {
        val keyboard = keyboard ?: return
        showEnter()
        val zhuyin = ready() && engine()!!.zhuyinActive()
        keyboard.setLayout(
            quickModes.layout()
                ?: fieldKeypad.layout()
                ?: numberPage.over(
                    layoutFor(languages.direct, languages.mode, keyboardType, zhuyin, settings, engine())
                )
        )
        keyboard.symbolsLocked = numberPage.locked
        keyboard.setShiftActive(input().shiftOnce)
        keyboard.shiftLocked = input().shiftLocked
        keepPasswordFromSpeech(keyboard)
        chrome().swipe.applyFor(keyboardType, languages.mode, editor.policy == TextPolicy.LITERAL)
    }

    val inputType: Int get() = editor.inputType

    fun showEnter() {
        val info = editor.info
        keyboard?.setEnterIcon(EditorTraits.enterIcon(info), EditorTraits.enterWord(info))
        keyboard?.setNewlineAllowed(EditorTraits.takesNewline(editor.inputType))
    }

    fun openChoices(heading: Int, items: List<MenuPanel.Item>) {
        openSurface(Surface.Menu)
        menuPanel?.setItems(items, heading, ::closePanels)
    }

    override fun openTranslation() = translation().toggle()

    private fun keepPasswordFromSpeech(keyboard: KeyboardView) {
        val secret = isPasswordField(service.currentInputEditorInfo?.inputType ?: 0)
        keyboard.secretField = secret
        candidates?.secretField = secret
        expanded?.secretField = secret
        preeditChip?.secretField = secret
        root?.findViewById<ReadingColumn>(R.id.reading_column)?.secretField = secret
    }

    fun blankReadings(blank: Boolean) {
        root?.findViewById<ReadingColumn>(R.id.reading_column)?.blank(blank)
    }

    fun showLetters() {
        if (quickModes.layout() != null) return quickModes.showLetters()
        fieldKeypad.dismiss()
        numberPage.close()
        applyKeyboardLayout()
        update()
    }

    fun update() {
        val engine = engine()
        val candidates = candidates
        if (engine == null) return
        if (!ready()) {
            if (candidates == null) return
            candidates.setCandidates(service.getString(R.string.dictionary_loading) + load().held, ArrayList())
            render()
            return
        }
        load().settle(engine.composing())
        val preedit = shownPreedit(engine, settings)
        val preeditStyle = if (editor.ownField) PreeditStyle.IN_OWN_FIELD else preeditStyle
        val composing = engine.composing()
        if (composing) {
            val inline = preeditStyle.inline(languages.mode, preedit.keys, preedit.inline)
            val japanese = languages.mode == MsimeEngine.MODE_JAPANESE
            val caret = if (inline.isEmpty()) null else preeditCaret.insideOf(inline, japanese)
            editor.compose(inline.ifEmpty { preedit.picked }, caret)
            if (preedit.picked.isNotEmpty()) editor.rememberSurroundings()
        } else {
            editor.settleComposing()
        }
        if (candidates == null) return
        if (!composing) candidates.resetPage()

        val label = preeditStyle.label(languages.mode, preedit.barKeys, preedit.bar)
            ?: preedit.bar.takeIf { !editor.ownField && preeditCaret.awayFromTheEnd }
        val swapped = if (label == preedit.bar) preedit.swapped else emptyList()
        val caret = preeditCaret.offsetIn(label)
        panels.spelled(engine.raw())
        panels.labelled = label != null
        panels.show(panels.surface.settle(composing))
        val surface = panels.surface
        val custom = surface.custom
        if (custom != null) {
            if (surface is Surface.Expanded) expanded!!.setCandidates(panelCandidates(custom))
            candidates.setCandidates("", panelCandidates(custom))
        } else if (surface is Surface.Expanded) {
            expanded!!.setCandidates(listed())
            if (composing) japanese().showReading(label, swapped, caret)
        } else if (surface == Surface.Keyboard) {
            val notice = notice()
            if (composing) {
                japanese().showReading(label, swapped, caret)
                val listed = listed()
                val spelling = label ?: preedit.bar
                val header = if (listed.isEmpty() && notice != null) "$spelling  $notice" else spelling
                candidates.setCandidates(header, listed, engine.zhuyinActive())
            } else if (notice != null) {
                candidates.setCandidates(notice, ArrayList())
            }
            keyboard?.setSpelling(keySpelling(engine, languages.mode))
        }
        render()
    }

    fun showNumberPage() {
        numberPage.open()
        applyKeyboardLayout()
        update()
    }

    fun showNumberGrid() {
        numberPage.openDigits()
        applyKeyboardLayout()
        update()
    }

    fun toggleSymbolLock() {
        numberPage.toggleLock()
        keyboard?.symbolsLocked = numberPage.locked
    }

    fun leaveSymbols() {
        numberPage.close()
        applyKeyboardLayout()
        update()
    }

    val picker = KeyboardPicker(service, service::switchInputMethod) { root?.windowToken }

    fun openSurface(surface: Surface) {
        panels.show(surface)
        render()
    }

    fun openPanel(tab: PanelTab) {
        if (!ready()) return
        unified().show(tab)
        openSurface(Surface.Custom(unified()))
    }

    fun backFromSearch(tab: PanelTab, locked: Boolean) {
        openPanel(tab)
        unified().lock(locked)
    }

    fun abandonTouchesExceptTyping() {
        val keys = keyboard
        if (keys != null && keys.holdsTyping()) keys.abandonOtherPresses() else abandonTouches()
    }

    fun abandonTouches() {
        root?.let {
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
            it.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        keyboard?.abandonPress()
    }

    fun hidePanel() {
        chrome().toolbar.closeEditor()
        chrome().adjust.cancel()
        panels.show(Surface.Keyboard)
        render()
        popup?.dismissAll()
        picker.dismiss()
    }

    fun expand() {
        val custom = panels.surface.custom
        if (custom != null) {
            openExpanded(panelCandidates(custom), custom)
        } else if (ready() && engine()!!.composing()) {
            openExpanded(listed(), null)
        }
    }

    fun followExpanded() {
        val view = expanded!!
        if (panels.surface !is Surface.Expanded) return
        if (engine()!!.composing()) view.setCandidates(listed()) else closeExpanded()
    }

    fun closeExpanded() {
        val surface = panels.surface as? Surface.Expanded ?: return
        panels.show(surface.over?.let { Surface.Custom(it) } ?: Surface.Keyboard)
        update()
    }

    fun close() {
        if (panels.surface is Surface.Expanded) {
            closeExpanded()
        } else {
            hidePanel()
            update()
        }
    }

    override fun ready(): Boolean = load().ready

    override val pinyinMissing: Boolean get() = load().outcome.pinyinMissing

    private fun notice(): String? = load().problem?.takeIf { it.worthRetrying }?.let { service.getString(it.notice) }

    override fun talking(): Boolean = features.talking

    override fun refresh() = update()

    override fun marksChanged() = panels.marksChanged()

    override fun showShift(active: Boolean) {
        keyboard?.setShiftActive(active)
        keyboard?.shiftLocked = input().shiftLocked
    }

    override fun turnCandidatePage(right: Boolean) {
        val candidates = candidates ?: return
        if (right) candidates.prevPage() else candidates.nextPage()
    }

    override fun committed(text: String) = quickModes.committed(text)

    override fun chosen(text: String) = features.chosen(text)

    override fun toolbarBuilt(toolbar: ViewGroup) = features.toolbarBuilt(toolbar)

    override fun openMenu() {
        if (!ready()) return
        openSurface(Surface.Menu)
        rebuildMenu()
    }

    override fun openKeyboardSwitcher() {
        if (!ready()) return
        val back = ::openMenu.takeIf { panels.surface == Surface.Menu }
        openSurface(Surface.Menu)
        menuPanel?.setItems(switcher().items(), R.string.tool_keyboards, back)
    }

    override fun openSettings() = service.startScreen(SettingsActivity::class.java)

    override fun openDictionary() = service.startScreen(DictionaryActivity::class.java)

    override fun openClipboard() {
        if (ready()) openSurface(Surface.Custom(clips()))
    }

    override fun openPhrases() {
        if (!ready()) return
        openSurface(Surface.Custom(clips()))
        clips().showPhrases()
    }

    fun useTool(tool: ToolbarTool) = chrome().tools.use(tool)

    override fun openEmoji() = openPanel(PanelTab.EMOJI)

    override fun openSymbols() = openPanel(PanelTab.SYMBOL)

    override fun closePanels() {
        hidePanel()
        update()
    }

    override fun enterCommands() = quickModes.enterCommands()

    override fun hideKeyboard() = service.requestHideSelf(0)

    private fun rebuildMenu() {
        menuPanel?.setItems(chrome().menu.items(::rebuildMenu, panelItems()), edit = chrome().toolbar::openEditor)
    }

    private fun panelItems() = panels.available.map { panel ->
        MenuPanel.Item(panel.title, panel.description, panel.icon) { openSurface(Surface.Custom(panel)) }
    } + listOfNotNull(menuPanel?.let { quickModes.menuItem(it, ::openMenu) })

    private fun render() {
        val engine = engine() ?: return
        val composing = engine.composing()
        val noticeOnly = !composing && panels.surface == Surface.Keyboard && ready() && notice() != null
        if (panels.render(composing, ready() && !noticeOnly)) root?.post { service.updateInputViewShown() }
        features.viewUpdated()
    }

    private fun openExpanded(listed: List<MsimeEngine.Candidate>, over: KeyboardPanel?) {
        val expanded = expanded ?: return
        expanded.setColumns(settings.expandedGridColumns())
        expanded.setCandidates(listed)
        expanded.resetPage()
        openSurface(Surface.Expanded(over))
    }

    private fun listed() = features.listed(engine()!!.candidates())

    private fun panelCandidates(panel: KeyboardPanel) =
        panel.candidates().mapIndexed { index, text -> MsimeEngine.Candidate(text, "", "panel", index) }

    private fun dp(value: Int): Int = (value * service.resources.displayMetrics.density).toInt()
}
