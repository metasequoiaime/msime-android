package app.msime.android.ime

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.RectF
import android.hardware.input.InputManager
import android.inputmethodservice.InputMethodService
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.credentials.CredentialEditor
import app.msime.android.credentials.CredentialVault
import app.msime.android.engine.convertText
import app.msime.android.home.MicPermissionActivity
import app.msime.android.keyboard.CancelSlide
import app.msime.android.keyboard.KeyPopup
import app.msime.android.keyboard.KeyboardView
import app.msime.android.net.DiagnosticNetLog
import app.msime.android.net.NetClient
import app.msime.android.net.NetFeature
import app.msime.android.panels.MicPress
import app.msime.android.panels.MicZone
import app.msime.android.panels.ToolbarView
import app.msime.android.panels.VoiceCardView
import app.msime.android.panels.VoiceHintView
import app.msime.android.panels.VoicePanelView
import app.msime.android.panels.toolbarMicrophone
import app.msime.android.privacy.PrivacyGate
import app.msime.android.privacy.isPasswordField
import app.msime.android.services.NetworkNotices
import app.msime.android.services.voice.CuePlayer
import app.msime.android.services.voice.MicrophoneRecorder
import app.msime.android.services.voice.Recorder
import app.msime.android.services.voice.Scheduler
import app.msime.android.services.voice.StartVibration
import app.msime.android.services.voice.TextConverter
import app.msime.android.services.voice.VoicePhase
import app.msime.android.services.voice.VoiceProblem
import app.msime.android.services.voice.VoiceServices
import app.msime.android.services.voice.VoiceSession
import app.msime.android.services.voice.local.LocalVoice
import app.msime.android.services.voice.localVoice
import app.msime.android.services.voice.mainLoopExecutor
import app.msime.android.services.voice.mainLoopScheduler
import app.msime.android.services.voice.voiceWorkers
import app.msime.android.settings.NetworkConsent
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.VoiceSettings
import app.msime.android.settings.tokenKey
import app.msime.android.theme.Ui
import java.util.concurrent.Executor

class VoiceHost(
    private val context: Context,
    editor: EditorGateway,
    private val info: () -> EditorInfo?,
    private val composing: () -> Boolean,
    private val closePanels: () -> Unit,
    recorder: Recorder = MicrophoneRecorder(),
    private val scheduler: Scheduler = mainLoopScheduler(),
    background: Executor = voiceWorkers(),
    credentials: CredentialEditor = CredentialEditor.open(context),
    vault: CredentialVault = CredentialVault.open(context),
    converter: TextConverter = TextConverter { it },
    private val local: LocalVoice = localVoice(context, scheduler)
) : KeyboardFeature {
    constructor(
        service: InputMethodService,
        editor: EditorGateway,
        engine: () -> MsimeEngine?,
        closePanels: () -> Unit
    ) : this(
        context = service,
        editor = editor,
        info = { service.currentInputEditorInfo },
        composing = { engine()?.composing() == true },
        closePanels = closePanels,
        converter = TextConverter { engine()?.convertText(it) ?: it }
    )

    private val store = SettingsStore(context)
    private val settings = VoiceSettings(store)
    private val privacy = PrivacyGate()
    private val notices = NetworkNotices(store, NetworkConsent(context))
    private val main = mainLoopExecutor()
    private val client = NetClient(
        store,
        NetworkNotices.gate(context, store) { privacy.sensitive },
        main,
        DiagnosticNetLog.of(context),
        credentials = vault
    )
    private val target = VoiceEditorTarget(editor)
    private val session =
        VoiceSession(recorder, target, main, scheduler, converter, CuePlayer(scheduler), ::recordingStarted) {
            render()
        }
    private val voice = VoiceInput(
        settings,
        VoiceServices(settings, credentials, client, background, scheduler, local),
        session,
        ::facts,
        { context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED },
        { context.startActivity(MicPermissionActivity.intent(context)) },
        ::openVoiceSettings,
        { !notices.pending(NetFeature.VOICE) }
    )

    private val startVibration = StartVibration(context)

    private val memoryWatch = MemoryPressure(local::memoryTight)

    init {
        context.registerComponentCallbacks(memoryWatch)
    }

    private val hotkeys = VoiceHotkeys(Shortcuts(), store)
    private var holdingDevice: Int? = null
    private val inputDevices = context.getSystemService(Context.INPUT_SERVICE) as InputManager
    private val deviceWatch = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(deviceId: Int) = Unit

        override fun onInputDeviceChanged(deviceId: Int) = Unit

        override fun onInputDeviceRemoved(deviceId: Int) = deviceRemoved(deviceId)
    }

    init {
        inputDevices.registerInputDeviceListener(deviceWatch, null)
    }

    private var panel: VoicePanelView? = null
    private var card: VoiceCardView? = null
    private var hint: VoiceHintView? = null
    private var keyboard: KeyboardView? = null
    private var fromSpace = false
    private var spaceTaken = false
    private var spaceHint = false
    private var toolbarView: ToolbarView? = null
    private var button: ImageButton? = null
    private var micPopup: KeyPopup? = null
    private var micSlide: CancelSlide? = null
    private var micPress: MicPress? = null
    private var micDownX = 0f
    private var fromMic = false
    private var micTaken = false
    private var micHolding = false
    private var heldSpaceTapDue = false
    private var panelShown = false

    override fun attached(root: View) {
        val keys: FrameLayout = root.findViewById(R.id.content_area)
        val column: LinearLayout = root.findViewById(R.id.panel_root)
        val panelView = VoicePanelView(root.context)
        panelView.isClickable = true
        panelView.visibility = View.GONE
        panelView.listener = object : VoicePanelView.Listener {
            override fun onCancel() = session.cancel()

            override fun onDone() = session.finish()

            override fun onOpenSettings() = voice.followHint()
        }
        keys.addView(
            panelView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        val cardView = VoiceCardView(root.context)
        cardView.onCopy = ::copy
        cardView.onClose = session::dismissCard
        column.addView(cardView, 0)
        val hintView = VoiceHintView(root.context)
        hintView.onAction = voice::followHint
        hintView.onClose = session::cancel
        column.addView(hintView, 1)
        hint = hintView
        keyboard = root.findViewById(R.id.keyboard_view)
        micPopup = KeyPopup(root.findViewById(R.id.popup_overlay))
        micSlide = CancelSlide(root) { micPopup }
        panel = panelView
        card = cardView
        panelShown = false
        refresh()
        render()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun toolbarBuilt(toolbar: ViewGroup) {
        micPopup?.refreshColors()
        val themed = toolbar.context
        val mic = toolbarMicrophone(themed)
        mic.setOnClickListener { tapMicrophone() }
        mic.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    micDownX = event.rawX
                    view.isPressed = true
                    micPress?.cancel()
                    micPress = press(view).also { it.down(event.rawX, event.rawY) }
                }

                MotionEvent.ACTION_MOVE -> micPress?.move(event.rawX, event.rawY)

                MotionEvent.ACTION_UP -> {
                    view.isPressed = false
                    micPress?.up()
                }

                MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    micPress?.cancel()
                }
            }
            true
        }
        toolbarView?.microphone(null)
        toolbarView = toolbar as ToolbarView
        button = mic
        refresh()
    }

    override fun inputStarted(info: EditorInfo?, restarting: Boolean) {
        if (!restarting) {
            dropShortcuts()
            session.dismissStatus()
        }
        privacy.onEditor(info?.inputType ?: 0, info?.imeOptions ?: 0)
        target.editorStarted(restarting)
        refresh()
    }

    fun targetChanging() {
        dropShortcuts()
        session.dismissStatus()
        target.editorStarted(restarting = false)
    }

    override fun viewUpdated() {
        target.shown()
        refresh()
    }

    override fun inputViewStarted() = refresh()

    override fun inputViewFinished() {
        hotkeys.reset()
        micSlide?.finish()
        target.hidden()
        session.keyboardHidden()
        session.dismissStatus()
    }

    override fun selectionChanged(start: Int, end: Int, composingStart: Int, composingEnd: Int) {
        if (target.cursorLeft(start, end, composingStart, composingEnd)) session.cursorLeftPreedit()
    }

    override val talking: Boolean
        get() = session.state.phase != VoicePhase.IDLE

    override val hearingSpace: Boolean
        get() = fromSpace && spaceTaken && session.state.phase != VoicePhase.IDLE

    override var spaceHoldFelt = false
        private set

    override fun holdSpace() {
        spaceHoldFelt = false
        if (session.state.phase == VoicePhase.RECORDING) return
        fromSpace = true
        spaceHint = true
        heldSpaceTapDue = false
        spaceTaken = voice.spaceHeld()
        if (spaceTaken) {
            spaceHint = false
            session.hold()
        }
        render()
    }

    override fun talk() = voice.micTapped()

    override fun releaseSpace(cancelled: Boolean): Boolean {
        val heard = hearingSpace
        val taken = spaceTaken
        fromSpace = false
        spaceTaken = false
        if (heard) voice.micReleased(if (cancelled) MicZone.CANCEL else MicZone.NONE)
        session.letGo()
        render()
        heldSpaceTapDue = !taken && !cancelled && spaceHint
        return taken
    }

    override fun softKey() {
        if (heldSpaceTapDue) {
            heldSpaceTapDue = false
            return
        }
        dismissSpaceHint()
    }

    private val lastSentencePending: Boolean
        get() = session.state.phase.let { it == VoicePhase.RECOGNIZING || it == VoicePhase.POLISHING }

    private fun tapMicrophone() {
        if (lastSentencePending) return
        if (session.state.phase == VoicePhase.RECORDING) return voice.micTapped()
        startFromMicrophone(voice::micTapped)
    }

    private fun startFromMicrophone(begin: () -> Unit) {
        fromMic = true
        spaceHint = true
        heldSpaceTapDue = false
        begin()
        micTaken = session.state.phase == VoicePhase.RECORDING
        if (micTaken) spaceHint = false
        fromMic = false
        render()
    }

    private fun press(anchor: View) = MicPress(
        store.longPressDelay(),
        Ui.dp(anchor.context, MIC_TRAVEL_DP).toFloat(),
        { millis, action -> scheduler.after(millis.toLong(), action) },
        object : MicPress.Listener {
            override fun tapped() {
                anchor.performClick()
            }

            override fun holdStarted() {
                if (lastSentencePending) return
                startFromMicrophone {
                    voice.micHeld()
                    if (session.state.phase == VoicePhase.RECORDING) {
                        micHolding = true
                        session.hold()
                    }
                }
            }

            override fun dragged(raised: Float, across: Float) {
                val slide = micSlide ?: return
                if (slide.showing || (micHolding && session.state.phase != VoicePhase.IDLE)) {
                    slide.follow({ popup -> anchorOf(anchor, popup) }, raised, across)
                }
            }

            override fun released(zone: MicZone) {
                val held = micHolding
                micHolding = false
                val abandoned = micSlide?.finish() == true
                if (held) voice.micReleased(if (abandoned) MicZone.CANCEL else zone)
                session.letGo()
                render()
            }
        }
    )

    private fun anchorOf(view: View, popup: KeyPopup): RectF {
        val at = IntArray(2)
        view.getLocationOnScreen(at)
        val pressed = popup.toOverlayX(micDownX)
        val top = popup.toOverlayY(at[1].toFloat())
        return RectF(pressed, top, pressed, top + view.height)
    }

    private fun dismissSpaceHint() {
        if (spaceHint) session.dismissStatus()
    }

    override fun key(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) return voice.backPressed()
        if (shortcut(event)) return true
        if (event.unicodeChar != 0 || event.keyCode in EDITING_KEYS) dismissSpaceHint()
        if (event.unicodeChar != 0) session.keyTyped()
        return false
    }

    override fun keyUp(event: KeyEvent): Boolean = hotkeys.up(event.keyCode)

    fun deviceRemoved(id: Int) {
        if (id != holdingDevice) return
        hotkeys.letGo()
        hotkeys.reset()
    }

    private fun shortcut(event: KeyEvent): Boolean {
        val idle = session.state.phase != VoicePhase.RECORDING
        val handled = hotkeys.down(
            Stroke(event.keyCode, ctrl = event.isCtrlPressed, meta = event.isMetaPressed, repeat = event.repeatCount)
        )
        if (idle && session.state.phase == VoicePhase.RECORDING) holdingDevice = event.deviceId
        return handled
    }

    private fun dropShortcuts() {
        hotkeys.reset()
        session.keyboardHidden()
    }

    override fun destroyed() {
        inputDevices.unregisterInputDeviceListener(deviceWatch)
        session.destroy()
        client.cancelAll()
        context.unregisterComponentCallbacks(memoryWatch)
        local.close()
    }

    private fun recordingStarted() {
        startVibration()
        if (fromSpace) spaceHoldFelt = true
    }

    private fun openVoiceSettings(problem: VoiceProblem) {
        val intent = Intent(context, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, "voice")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        when (problem) {
            VoiceProblem.NOT_SET_UP -> intent.putExtra(
                SettingsActivity.EXTRA_ANCHOR,
                SettingKeys.VoiceInputVoiceInput.KEY
            )

            VoiceProblem.LOCAL_UNAVAILABLE -> intent.putExtra(SettingsActivity.EXTRA_VOICE_DOWNLOAD, true)

            VoiceProblem.TOKEN_MISSING ->
                intent.putExtra(SettingsActivity.EXTRA_ANCHOR, settings.asrProvider.tokenKey())

            else -> Unit
        }
        context.startActivity(intent)
    }

    private fun refresh() {
        keyboard?.talksOnSpace = voice.spaceTalks
        toolbarView?.microphone(button.takeIf { store.voiceKeyOnToolbar() && voice.toolbarOffers })
        voice.settingsChanged()
    }

    private fun facts(): EditorFacts {
        val current = info()
        return EditorFacts(
            password = isPasswordField(current?.inputType ?: 0),
            noLearning = (current?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0,
            composing = composing()
        )
    }

    private fun render() {
        val state = session.state
        if ((spaceTaken || micTaken) && session.microphoneFailed) {
            spaceTaken = false
            spaceHint = true
        }
        val failureToBeSaid = micTaken && session.microphoneFailed && state.status == null
        if (state.phase == VoicePhase.IDLE && !failureToBeSaid) micTaken = false
        if (state.status == null && !fromSpace && !fromMic && !failureToBeSaid) spaceHint = false
        card?.render(state.card)
        val model = voicePanelModel(state, hearingSpace || micHolding) { context.getString(it) }
        val beside = spaceHint && state.phase == VoicePhase.IDLE
        hint?.render(model.takeIf { beside })
        val view = panel ?: return
        if (model == null || beside) {
            view.visibility = View.GONE
            panelShown = false
            return
        }
        val opening = !panelShown
        panelShown = true
        if (opening) closePanels()
        view.render(model)
        view.visibility = View.VISIBLE
    }

    private fun copy(text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("voice", text))
    }

    private inner class Shortcuts : VoiceHotkeys.Target {
        override val available: Boolean
            get() = settings.enabled && !facts().password && target.current() != null
        override val recording: Boolean
            get() = session.state.phase == VoicePhase.RECORDING
        override val spaceLocks: Boolean
            get() = settings.holdLock

        override fun hold() = voice.shortcutHeld()

        override fun release() = voice.micReleased(MicZone.NONE)

        override fun toggle() = voice.shortcutTapped()

        override fun lock() = session.lock()

        override fun cancel() = session.cancel()
    }

    private companion object {
        const val MIC_TRAVEL_DP = 48f
        val EDITING_KEYS = setOf(
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_FORWARD_DEL,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER
        )
    }
}
