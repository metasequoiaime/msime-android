/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 * Shell interaction model (popup menus, expanded candidates, picker,
 * clipboard window, key feedbacks) adapted from fcitx5-android; see NOTICE.md.
 */
package app.msime.android.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Region
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.msime.android.R
import app.msime.android.clipboard.ClipboardHistory
import app.msime.android.clipboard.ClipboardPanel
import app.msime.android.data.ClipboardCapture
import app.msime.android.data.QuickPhraseLoader
import app.msime.android.dictionary.DictionaryActivity
import app.msime.android.ime.EditorEntry
import app.msime.android.ime.EditorGateway
import app.msime.android.ime.EditorTraits
import app.msime.android.ime.EngineConfigurator
import app.msime.android.ime.InputController
import app.msime.android.ime.KeyMenus
import app.msime.android.ime.KeyboardFeatures
import app.msime.android.ime.LanguageState
import app.msime.android.ime.PanelHost
import app.msime.android.ime.PrivacyGate
import app.msime.android.ime.ServiceRecords
import app.msime.android.ime.Surface
import app.msime.android.input.InputFeedbacks
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.ExpandedCandidateView
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardLayout
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.PreeditChip
import app.msime.android.panels.KeyboardPanel
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.theme.ThemeManager
import java.io.File
import java.util.Locale

class MsimeInputService :
    InputMethodService(),
    KeyboardView.Listener,
    CandidateView.Listener,
    PanelView.Listener,
    ClipboardPanel.Listener,
    ExpandedCandidateView.Listener {

    private var engine: MsimeEngine? = null
    private val liveEngine: MsimeEngine
        get() = engine!!
    private lateinit var settings: SettingsStore
    private lateinit var clipboard: ClipboardHistory
    private lateinit var configurator: EngineConfigurator

    private var rootView: FrameLayout? = null
    private var candidateView: CandidateView? = null
    private var keyboardView: KeyboardView? = null
    private var panelView: PanelView? = null
    private var clipboardPanel: ClipboardPanel? = null
    private var menuPanel: MenuPanel? = null
    private var expandedView: ExpandedCandidateView? = null
    private var panelContainer: FrameLayout? = null
    private var popupOverlay: FrameLayout? = null
    private var toolbar: LinearLayout? = null
    private var preeditChip: PreeditChip? = null
    private var keyPopup: KeyPopup? = null

    private val privacy = PrivacyGate()
    private val editorEntry by lazy { EditorEntry(languages) { engine?.clear() } }
    private var emojiCategory = 0
    private var uiContext: Context? = null

    private lateinit var languages: LanguageState
    private val editor = EditorGateway({ currentInputConnection }, { currentInputEditorInfo }) { records.committed(it) }
    private lateinit var records: ServiceRecords
    private lateinit var input: InputController
    private val inputMode: Int
        get() = languages.mode
    private var keyboardType = SettingsStore.KEYBOARD_26
    private val panels = PanelHost(panelActions())
    private val features = KeyboardFeatures()
    private val menus = KeyMenus({ keyPopup }, { keyboardView }, menuActions())
    private var pickerTab = 0
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var capture: ClipboardCapture

    @Volatile
    private var engineReady = false

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        configurator = EngineConfigurator(this, settings) { updateView() }
        languages = LanguageState(settings)
        records = ServiceRecords(this, settings, privacy)
        records.started()
        input = InputController({ liveEngine }, editor, languages, settings, records, inputHost())
        clipboard = ClipboardHistory(this)
        clipboard.setLimit(settings.clipboardLimit())
        InputFeedbacks.init(this)
        val target = MsimeEngine()
        engine = target
        capture = ClipboardCapture(this, clipboard, settings) { !privacy.sensitive }
        capture.start(::refreshClipboardPanel)
        records.loadDictionaries {
            AssetInstaller.installIfNeeded(this)
            val dictDir = AssetInstaller.dictDir(this)
            target.init(
                File(dictDir, "pinyin.dict").absolutePath,
                File(dictDir, "english.dict").absolutePath,
                AssetInstaller.userDataDir(this).absolutePath
            )
            target.importUserDictionary(AssetInstaller.userDictFile(this).absolutePath)
            target.loadZhuyin(File(dictDir, "zhuyin.dict").absolutePath)
            QuickPhraseLoader(
                { settings.getString(SettingsStore.K_QUICK_PHRASES, "") },
                target::importQuickPhrases,
                { settings.setString(SettingsStore.K_QUICK_PHRASES, null) }
            ).load()
            engineReady = true
            handler.post {
                applySettings()
                applyKeyboardLayout()
                updateView()
            }
        }
    }

    override fun onDestroy() {
        capture.stop()
        records.stopped()
        val current = engine
        if (current != null) {
            if (engineReady) current.saveUserDictionary()
            current.close()
            engine = null
        }
        features.destroyed()
        super.onDestroy()
    }

    private fun refreshClipboardPanel() {
        val panel = clipboardPanel
        if (panels.surface == Surface.Clipboard && panel != null) {
            handler.post { panel.setEntries(clipboard.entryList()) }
        }
    }

    override fun onCreateInputView(): View {
        val context = ContextThemeWrapper(this, R.style.Theme_Msime)
        uiContext = context
        val root = LayoutInflater.from(context).inflate(R.layout.ime_input, null) as FrameLayout
        rootView = root
        makeWindowTransparent()
        root.post(::makeWindowTransparent)
        preeditChip = root.findViewById(R.id.preedit_chip)
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, 0, 0, dp(12))
            insets
        }
        toolbar = root.findViewById(R.id.toolbar)
        buildToolbar()
        val candidates: CandidateView = root.findViewById(R.id.candidate_view)
        val keyboard: KeyboardView = root.findViewById(R.id.keyboard_view)
        val container: FrameLayout = root.findViewById(R.id.panel_container)
        val expanded: ExpandedCandidateView = root.findViewById(R.id.expanded_container)
        val overlay: FrameLayout = root.findViewById(R.id.popup_overlay)
        candidateView = candidates
        keyboardView = keyboard
        panelContainer = container
        expandedView = expanded
        popupOverlay = overlay
        val popup = KeyPopup(overlay)
        keyPopup = popup
        keyboard.setKeyPopup(popup)

        val picker = PanelView(context)
        val clips = ClipboardPanel(context)
        val menu = MenuPanel(context)
        panelView = picker
        clipboardPanel = clips
        menuPanel = menu
        container.addView(picker, matchParent())
        container.addView(clips, matchParent())
        container.addView(menu, matchParent())
        container.visibility = View.GONE
        clips.visibility = View.GONE
        menu.visibility = View.GONE
        menu.setOnClose {
            hidePanel()
            updateView()
        }
        expanded.visibility = View.GONE
        panels.attach(
            PanelHost.Views(toolbar!!, candidates, preeditChip, keyboard, expanded, container, picker, clips, menu)
        )

        candidates.setListener(this)
        keyboard.setListener(this)
        picker.setListener(this)
        clips.setListener(this)
        expanded.setListener(this)
        features.attached(root)
        applyKeyboardLayout()
        updateView()
        return root
    }

    private fun matchParent() = FrameLayout.LayoutParams(
        FrameLayout.LayoutParams.MATCH_PARENT,
        FrameLayout.LayoutParams.MATCH_PARENT
    )

    private fun makeWindowTransparent() {
        try {
            val target = window?.window ?: return
            target.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            target.decorView?.setBackgroundColor(Color.TRANSPARENT)
        } catch (ignored: Exception) {
        }
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onComputeInsets(outInsets: InputMethodService.Insets) {
        super.onComputeInsets(outInsets)
        val chip = preeditChip
        val root = rootView
        if (chip == null || chip.visibility != View.VISIBLE || chip.height == 0 || root == null) {
            return
        }
        val chipHeight = chip.height
        outInsets.contentTopInsets += chipHeight
        outInsets.visibleTopInsets += chipHeight
        val region = Region()
        region.set(0, chipHeight, root.width, root.height)
        if (chip.width > 0) {
            region.op(0, 0, chip.width, chipHeight, Region.Op.UNION)
        }
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(region)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        InputFeedbacks.syncSystemPrefs(this)
        makeWindowTransparent()
        if (engineReady) {
            applySettings()
        }
        engine?.clear()
        hidePanel()
        closeExpanded()
        keyPopup?.dismissAll()
        applyKeyboardLayout()
        updateView()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        engine?.saveUserDictionary()
        if (panels.surface.custom != null) hidePanel()
        features.inputViewFinished()
        super.onFinishInputView(finishingInput)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        features.trimMemory()
        if (panels.surface.custom != null) hidePanel()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        features.inputStarted(attribute, restarting)
        val inputType = attribute?.inputType ?: 0
        privacy.onEditor(inputType, attribute?.imeOptions ?: 0)
        applyLearning()
        records.inputStarted(settings.chineseScheme())
        input.disarm()
        editorEntry.enter(inputType, restarting)
        applyMode()
        updateView()
    }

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
        features.selectionChanged(newSelStart, newSelEnd)
        input.selectionChanged(newSelStart, newSelEnd)
    }

    private fun applyLearning() {
        val allowed = privacy.allowsLearning(
            settings.getBool(SettingKeys.AndroidLearning.STORAGE, SettingKeys.AndroidLearning.DEFAULT)
        )
        engine?.setOption(MsimeEngine.OPT_LEARNING, allowed)
    }

    private fun applySettings() {
        val engine = engine ?: return
        keyboardType = settings.keyboardType()
        configurator.apply(engine, keyboardType)
        applyLearning()
        clipboard.setLimit(settings.clipboardLimit())
        applyMode()
        keyboardView?.refreshColors()
        candidateView?.refreshColors()
        preeditChip?.refreshColors()
        panelView?.refreshColors()
        clipboardPanel?.refreshColors()
        menuPanel?.refreshColors()
        val expanded = expandedView
        if (expanded != null) {
            expanded.setColumns(settings.expandedGridColumns())
            expanded.refreshColors()
        }
        keyPopup?.refreshColors()
        buildToolbar()
    }

    private fun applyMode() {
        engine?.setMode(languages.refresh())
        keyboardView?.setLanguageLabel(if (inputMode == MsimeEngine.MODE_CHINESE) "拼音" else "English")
    }

    private fun buildToolbar() {
        val bar = toolbar ?: return
        bar.removeAllViews()
        val ctx = uiContext ?: this
        val iconColor = ThemeManager.keyboardPalette(ctx).candidateText
        val padH = dp(11)
        bar.setPadding(padH, 0, padH, 0)
        addToolbarIcon(R.drawable.ic_grid_4, iconColor) { openMenuPanel() }
        addToolbarSpace()
        addToolbarIcon(R.drawable.ic_settings, iconColor) { openSettings() }
        addToolbarSpace()
        addToolbarIcon(R.drawable.ic_translate, iconColor) { onToolbarAction("trad") }
        addToolbarSpace()
        addToolbarIcon(R.drawable.ic_clipboard, iconColor) { openClipboardPanel() }
        addToolbarSpace()
        addToolbarIcon(R.drawable.ic_material_mood, iconColor) { openEmojiPanel() }
        features.toolbarBuilt(bar)
    }

    private fun addToolbarSpace() {
        val ctx = uiContext ?: this
        val space = View(ctx)
        toolbar!!.addView(space, LinearLayout.LayoutParams(0, 1, 1f))
    }

    private fun addToolbarIcon(drawableRes: Int, tint: Int, onClick: View.OnClickListener) {
        val ctx = uiContext ?: this
        val button = ImageButton(ctx)
        button.setImageResource(drawableRes)
        button.setColorFilter(tint)
        button.scaleType = ImageView.ScaleType.CENTER_INSIDE
        button.setBackgroundResource(android.R.drawable.list_selector_background)
        button.setPadding(0, 0, 0, 0)
        button.setOnClickListener(onClick)
        button.layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
        toolbar!!.addView(button)
    }

    private fun openMenuPanel() {
        if (!engineReady) return
        openSurface(Surface.Menu)
        rebuildMenu()
    }

    private fun rebuildMenu() {
        val menu = menuPanel ?: return
        val chinesePunct = settings.getBool(
            SettingKeys.AndroidChinesePunctuation.STORAGE,
            SettingKeys.AndroidChinesePunctuation.DEFAULT
        )
        val fullWidth = settings.getBool(SettingKeys.AndroidFullWidth.STORAGE, SettingKeys.AndroidFullWidth.DEFAULT)
        val traditional = settings.getBool(SettingKeys.InputCharacterSet.STORAGE, SettingKeys.InputCharacterSet.DEFAULT)
        val items = ArrayList<MenuPanel.Item>()
        items.add(
            MenuPanel.Item(if (chinesePunct) "中文标点" else "英文标点", "点击切换中 / 英文标点") {
                onToolbarAction("punct")
                rebuildMenu()
            }
        )
        items.add(
            MenuPanel.Item(if (fullWidth) "全角字符" else "半角字符", "点击切换全角 / 半角") {
                onToolbarAction("width")
                rebuildMenu()
            }
        )
        items.add(
            MenuPanel.Item(if (traditional) "繁体输出" else "简体输出", "点击切换简 / 繁体") {
                onToolbarAction("trad")
                rebuildMenu()
            }
        )
        items.add(MenuPanel.Item("符号", "标点 / 数学 / 序号 / 箭头…", ::openSymbolPanel))
        items.add(MenuPanel.Item("表情", "Emoji / 最近使用", ::openEmojiPanel))
        items.add(MenuPanel.Item("剪贴板", "历史记录 · 置顶 · 清空", ::openClipboardPanel))
        for (panel in panels.available) {
            items.add(MenuPanel.Item(panel.title, panel.description) { openSurface(Surface.Custom(panel)) })
        }
        items.add(MenuPanel.Item("用户词库与短语", "管理词条与快捷短语", ::openDictionary))
        items.add(MenuPanel.Item("设置", "布局 · 主题 · 键盘交互 · 模糊音", ::openSettings))
        menu.setItems(items)
    }

    private fun openDictionary() {
        val intent = Intent(this, DictionaryActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun onToolbarAction(action: String) {
        when (action) {
            "lang" -> toggleLanguage()

            "trad" -> {
                val current = settings.getBool(
                    SettingKeys.InputCharacterSet.STORAGE,
                    SettingKeys.InputCharacterSet.DEFAULT
                )
                settings.setBool(SettingKeys.InputCharacterSet.STORAGE, !current)
                liveEngine.setOption(MsimeEngine.OPT_TRADITIONAL, !current)
                toast(if (!current) "繁体输出" else "简体输出")
                updateView()
            }

            "punct" -> {
                val current = settings.getBool(
                    SettingKeys.AndroidChinesePunctuation.STORAGE,
                    SettingKeys.AndroidChinesePunctuation.DEFAULT
                )
                settings.setBool(SettingKeys.AndroidChinesePunctuation.STORAGE, !current)
                liveEngine.setOption(MsimeEngine.OPT_CHINESE_PUNCTUATION, !current)
                toast(if (!current) "中文标点" else "英文标点")
            }

            "width" -> {
                val current = settings.getBool(
                    SettingKeys.AndroidFullWidth.STORAGE,
                    SettingKeys.AndroidFullWidth.DEFAULT
                )
                settings.setBool(SettingKeys.AndroidFullWidth.STORAGE, !current)
                liveEngine.setOption(MsimeEngine.OPT_FULL_WIDTH, !current)
                toast(if (!current) "全角" else "半角")
            }

            "settings" -> openSettings()
        }
    }

    private fun toast(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun applyKeyboardLayout() {
        val keyboard = keyboardView ?: return
        val info = currentInputEditorInfo
        keyboard.setEnterIcon(info?.let { EditorTraits.enterIcon(it.inputType, it.imeOptions) } ?: "enter")
        if (languages.direct) {
            keyboard.setLayout(KeyboardLayout.QWERTY)
        } else if (keyboardType == SettingsStore.KEYBOARD_26) {
            if (settings.chineseScheme() == SettingsStore.SCHEME_ZHUYIN) {
                keyboard.setLayout(KeyboardLayout.ZHUYIN)
            } else {
                keyboard.setLayout(KeyboardLayout.QWERTY)
            }
        } else {
            keyboard.setLayout(KeyboardLayout.NINE_KEY)
        }
        keyboard.setShiftActive(input.shiftOnce)
    }

    override fun onKey(key: KeyboardLayouts.Key, action: Int) {
        if (engine == null) return
        val pressed = key.action
        if (!engineReady && pressed != KeyAction.Language) return
        if (!KeyboardLayouts.isSpaceTap(pressed, action)) input.disarm()
        if (action == KeyboardLayouts.ACTION_LONG_PRESS) {
            handleLongPress(key)
            return
        }
        when (pressed) {
            is KeyAction.Letter -> input.letter(pressed.char)

            is KeyAction.Digit -> input.digit(pressed.digit, action)

            is KeyAction.Punctuation -> input.punctuation(pressed.ascii)

            is KeyAction.Zhuyin -> input.zhuyin(pressed.code)

            is KeyAction.Literal -> input.commit(pressed.text)

            KeyAction.Space ->
                if (action == KeyboardLayouts.ACTION_SWIPE_LEFT || action == KeyboardLayouts.ACTION_SWIPE_RIGHT) {
                    input.swipeSpace(action == KeyboardLayouts.ACTION_SWIPE_RIGHT)
                } else {
                    input.space()
                }

            KeyAction.Delete -> input.delete(action)

            KeyAction.Enter -> input.enter()

            KeyAction.Shift -> input.toggleShift()

            KeyAction.Language -> toggleLanguage()

            KeyAction.Symbols -> openSymbolPanel()
        }
    }

    private fun inputHost() = object : InputController.Host {
        override fun refresh() = updateView()

        override fun showShift(active: Boolean) {
            keyboardView!!.setShiftActive(active)
        }

        override fun turnCandidatePage(right: Boolean) {
            val candidates = candidateView ?: return
            if (right) candidates.prevPage() else candidates.nextPage()
        }
    }

    override fun onHeightChanged() {
        rootView?.post { updateInputViewShown() }
    }

    private fun handleLongPress(key: KeyboardLayouts.Key) {
        when (val pressed = key.action) {
            KeyAction.Space -> menus.space()

            KeyAction.Punctuation(',') -> menus.punctuation()

            KeyAction.Punctuation('.') -> menus.symbols()

            KeyAction.Enter -> openEmojiPanel()

            KeyAction.Language -> {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager?
                imm?.showInputMethodPicker()
            }

            KeyAction.Digit('1') -> openSymbolPanel()

            is KeyAction.Letter -> input.commit(pressed.char.toString().uppercase(Locale.getDefault()))

            else -> Unit
        }
    }

    private fun menuActions() = KeyMenus.Actions(
        { inputMode == MsimeEngine.MODE_CHINESE },
        ::toggleLanguage,
        ::openClipboardPanel,
        ::openEmojiPanel,
        ::openSymbolPanel,
        { requestHideSelf(0) },
        ::openSettings,
        ::openDictionary
    )

    private fun toggleLanguage() {
        input.disarm()
        liveEngine.clear()
        liveEngine.setMode(languages.toggle())
        applyKeyboardLayout()
        updateView()
        toast(if (inputMode == MsimeEngine.MODE_CHINESE) "中文输入" else "英文输入")
    }

    private fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    override fun onCandidateSelected(indexInAll: Int) {
        if (!engineReady) return
        panels.surface.custom?.let {
            it.picked(indexInAll)
            updateView()
            return
        }
        input.select(indexInAll)
        val expanded = expandedView!!
        if (panels.surface is Surface.Expanded) {
            if (liveEngine.composing()) {
                expanded.setCandidates(liveEngine.candidates())
            } else {
                closeExpanded()
            }
        }
    }

    override fun onCandidateLongPress(indexInAll: Int, text: String, rawX: Float, rawY: Float) {
        showCandidateMenu(text, rawX, rawY)
    }

    private fun showCandidateMenu(text: String, rawX: Float, rawY: Float) {
        val popup = keyPopup ?: return
        val items = ArrayList<KeyPopup.MenuItem>()
        if (!privacy.sensitive) {
            items.add(
                KeyPopup.MenuItem("置顶该候选") {
                    val pinned = liveEngine.pinCandidate(text)
                    toast(if (pinned) "已置顶：$text" else "当前候选无法置顶")
                    updateView()
                }
            )
            items.add(
                KeyPopup.MenuItem("从用户词库删除") {
                    val removed = liveEngine.deleteCandidate(text)
                    toast(if (removed) "已删除：$text" else "仅能删除用户词库中的词")
                    updateView()
                }
            )
        }
        items.add(
            KeyPopup.MenuItem("复制") {
                copyToClipboard("candidate", text)
                toast("已复制")
            }
        )
        val anchor: View = if (panels.surface is Surface.Expanded) expandedView!! else candidateView!!
        popup.showMenuAt(anchor, Math.round(rawX), Math.round(rawY), items)
    }

    private fun copyToClipboard(label: String, text: String) {
        val manager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager?
        manager?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    override fun onExpand() {
        val custom = panels.surface.custom
        if (custom != null) {
            openExpanded(panelCandidates(custom), custom)
        } else if (engineReady && liveEngine.composing()) {
            openExpanded(liveEngine.candidates(), null)
        }
    }

    private fun openExpanded(listed: List<MsimeEngine.Candidate>, over: KeyboardPanel?) {
        val expanded = expandedView ?: return
        expanded.setColumns(settings.expandedGridColumns())
        expanded.setCandidates(listed)
        expanded.resetPage()
        openSurface(Surface.Expanded(over))
    }

    private fun closeExpanded() {
        val surface = panels.surface as? Surface.Expanded ?: return
        panels.show(surface.over?.let { Surface.Custom(it) } ?: Surface.Keyboard)
        updateView()
    }

    private fun panelCandidates(panel: KeyboardPanel) =
        panel.candidates().mapIndexed { index, text -> MsimeEngine.Candidate(text, "", "panel", index) }

    override fun onBackspace() {
        input.delete(KeyboardLayouts.ACTION_TAP)
        val expanded = expandedView!!
        if (panels.surface is Surface.Expanded) {
            if (liveEngine.composing()) expanded.setCandidates(liveEngine.candidates()) else closeExpanded()
        }
    }

    override fun onClose() {
        if (panels.surface is Surface.Expanded) {
            closeExpanded()
        } else {
            hidePanel()
            updateView()
        }
    }

    private fun openSurface(surface: Surface) {
        panels.show(surface)
        render()
    }

    private fun render() {
        val composing = engine?.composing() == true
        if (panels.render(composing, engineReady)) rootView?.post { updateInputViewShown() }
        features.viewUpdated()
    }

    private fun hidePanel() {
        panels.show(Surface.Keyboard)
        render()
        keyPopup?.dismissAll()
    }

    private fun panelActions() = object : KeyboardPanel.Actions {
        override fun refresh() = updateView()

        override fun commit(text: String) = input.commit(text)

        override fun close() {
            hidePanel()
            updateView()
        }
    }

    private fun openSymbolPanel() {
        val engine = engine
        if (!engineReady || engine == null) return
        val groups = engine.symbolGroupCount()
        if (groups <= 0) return
        openSurface(Surface.Symbols)
        val tabs = ArrayList<String>()
        tabs.add("最近")
        for (i in 0 until groups) tabs.add(engine.symbolGroupName(i))
        pickerTab = 1
        panelView!!.setPageColumns(6)
        panelView!!.setTabs(tabs, pickerTab)
        updatePickerContent()
    }

    private fun openEmojiPanel() {
        val engine = engine
        if (!engineReady || engine == null) return
        val categories = engine.emojiCategoryCount()
        if (categories <= 0) {
            openSymbolPanel()
            return
        }
        openSurface(Surface.Emoji)
        val tabs = ArrayList<String>()
        tabs.add("最近")
        for (i in 0 until categories) tabs.add(engine.emojiCategoryName(i))
        pickerTab = 1
        emojiCategory = minOf(maxOf(0, emojiCategory), categories - 1)
        panelView!!.setPageColumns(6)
        panelView!!.setTabs(tabs, pickerTab)
        updatePickerContent()
    }

    private fun updatePickerContent() {
        val panel = panelView
        val engine = engine
        if (panel == null || engine == null) return
        val items = ArrayList<String>()
        if (panels.surface == Surface.Emoji) {
            if (pickerTab == 0) {
                items.addAll(getRecent("emoji"))
            } else {
                val cat = minOf(pickerTab - 1, maxOf(0, engine.emojiCategoryCount() - 1))
                emojiCategory = cat
                for (entry in engine.queryEmojiCategory(cat, 300)) {
                    items.add(entry.split('\u001f')[0])
                }
            }
            panel.setContent("表情", items, null)
        } else if (panels.surface == Surface.Symbols) {
            if (pickerTab == 0) {
                items.addAll(getRecent("symbol"))
            } else {
                val group = minOf(pickerTab - 1, maxOf(0, engine.symbolGroupCount() - 1))
                for (item in engine.symbolGroupItems(group)) items.add(item)
            }
            panel.setContent("符号", items, null)
        }
    }

    private fun openClipboardPanel() {
        openSurface(Surface.Clipboard)
        clipboard.setLimit(settings.clipboardLimit())
        clipboardPanel!!.setEntries(clipboard.entryList())
    }

    private fun getRecent(kind: String): MutableList<String> {
        val prefs = getSharedPreferences(PREFS_RECENT, Context.MODE_PRIVATE)
        val raw = prefs.getString(kind, "")
        val list = ArrayList<String>()
        if (raw.isNullOrEmpty()) return list
        for (item in raw.split(SEP)) {
            if (item.isNotEmpty()) list.add(item)
        }
        return list
    }

    private fun recordRecent(kind: String, text: String) {
        if (text.isEmpty() || privacy.sensitive) return
        val list = getRecent(kind)
        list.remove(text)
        list.add(0, text)
        while (list.size > RECENT_LIMIT) list.removeAt(list.size - 1)
        getSharedPreferences(PREFS_RECENT, Context.MODE_PRIVATE).edit()
            .putString(kind, list.joinToString(SEP))
            .apply()
    }

    override fun onItemTap(index: Int, text: String) {
        input.commit(text)
        if (panels.surface == Surface.Emoji) {
            recordRecent("emoji", text)
        } else if (panels.surface == Surface.Symbols) {
            recordRecent("symbol", text)
        }
    }

    override fun onItemLongPress(index: Int, text: String) {
        copyToClipboard("item", text)
        toast("已复制：$text")
    }

    override fun onTabSelected(index: Int) {
        pickerTab = index
        updatePickerContent()
    }

    override fun onBackToKeyboard() {
        hidePanel()
        updateView()
    }

    override fun onSpace() {
        input.space()
    }

    override fun onEnter() {
        input.enter()
    }

    override fun onEntryTap(text: String) {
        input.paste(text)
        hidePanel()
        updateView()
    }

    override fun onEntryLongPress(text: String) {
        val popup = keyPopup ?: return
        val items = ArrayList<KeyPopup.MenuItem>()
        val pinned = clipboard.isPinned(text)
        items.add(
            KeyPopup.MenuItem(if (pinned) "取消置顶" else "置顶") {
                clipboard.setPinned(text, !pinned)
                clipboardPanel!!.setEntries(clipboard.entryList())
            }
        )
        items.add(
            KeyPopup.MenuItem("删除") {
                clipboard.remove(text)
                clipboardPanel!!.setEntries(clipboard.entryList())
            }
        )
        popup.showMenu(clipboardPanel!!, items)
    }

    override fun onDeleteAll() {
        clipboard.clear()
        clipboardPanel!!.setEntries(clipboard.entryList())
    }

    private fun updateView() {
        val engine = engine
        val candidates = candidateView
        if (engine == null || candidates == null) return
        if (!engineReady) {
            candidates.setCandidates("词库加载中…", ArrayList())
            render()
            return
        }
        val preedit = engine.preedit()
        val composing = engine.composing()
        if (composing) {
            editor.compose(preedit)
        } else {
            editor.finishComposing()
        }

        panels.show(panels.surface.settle(composing))
        val surface = panels.surface
        val custom = surface.custom
        if (custom != null) {
            if (surface is Surface.Expanded) expandedView!!.setCandidates(panelCandidates(custom))
            candidates.setCandidates("", panelCandidates(custom))
        } else if (surface is Surface.Expanded) {
            expandedView!!.setCandidates(engine.candidates())
        } else if (surface == Surface.Keyboard) {
            if (composing) {
                preeditChip?.setText(preedit)
                candidates.setCandidates(preedit, engine.candidates())
            }
            keyboardView?.setComposingChinese(composing && inputMode == MsimeEngine.MODE_CHINESE)
        }
        render()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        input.disarm()
        if (event != null && (panels.key(event) || features.key(event))) return true
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (panels.surface is Surface.Expanded) {
                closeExpanded()
                return true
            }
            if (panels.surface.isPanel) {
                hidePanel()
                updateView()
                return true
            }
            if (engine?.composing() == true) {
                liveEngine.clear()
                updateView()
                return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_DEL && engine?.composing() == true) {
            liveEngine.backspace()
            updateView()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private companion object {
        const val PREFS_RECENT = "msime_recent"
        const val SEP = "\u001f"
        const val RECENT_LIMIT = 48
    }
}
