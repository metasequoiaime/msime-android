package app.msime.android.ime

import app.msime.android.R
import app.msime.android.panels.MicZone
import app.msime.android.panels.VoicePanelModel
import app.msime.android.services.describeRejection
import app.msime.android.services.voice.VoiceAccess
import app.msime.android.services.voice.VoiceContext
import app.msime.android.services.voice.VoicePhase
import app.msime.android.services.voice.VoiceProblem
import app.msime.android.services.voice.VoiceServices
import app.msime.android.services.voice.VoiceSession
import app.msime.android.services.voice.VoiceState
import app.msime.android.services.voice.VoiceStatus
import app.msime.android.services.voice.microphoneOffered
import app.msime.android.services.voice.text
import app.msime.android.services.voice.voiceAccess
import app.msime.android.settings.VoiceSettings

class EditorFacts(val password: Boolean, val noLearning: Boolean, val composing: Boolean)

class VoiceInput(
    private val settings: VoiceSettings,
    private val services: VoiceServices,
    private val session: VoiceSession,
    private val editor: () -> EditorFacts,
    private val permitted: () -> Boolean,
    private val askPermission: () -> Unit,
    private val openSetup: (VoiceProblem) -> Unit,
    private val consented: () -> Boolean
) {
    val spaceTalks: Boolean
        get() = microphoneOffered(settings.enabled || settings.undecided, editor().password)

    val toolbarOffers: Boolean
        get() = spaceTalks && !editor().composing

    fun micTapped() = toggle(::explain)

    fun micHeld() = hold(::explain)

    fun shortcutTapped() = toggle(askPermission)

    fun shortcutHeld() = hold(askPermission)

    fun spaceHeld(): Boolean {
        val facts = editor()
        val switchedOff = !settings.enabled && !settings.undecided
        if (facts.password || facts.composing || switchedOff) return false
        micHeld()
        return session.state.phase == VoicePhase.RECORDING
    }

    fun followHint() {
        val problem = (session.state.status as? VoiceStatus.Problem)?.problem ?: return
        session.dismissStatus()
        if (problem == VoiceProblem.PERMISSION_MISSING) askPermission() else openSetup(problem)
    }

    fun micReleased(zone: MicZone) {
        when {
            zone == MicZone.CANCEL -> if (session.state.phase != VoicePhase.IDLE) session.cancel()
            else -> session.finish()
        }
    }

    fun backPressed(): Boolean {
        val hinting = session.state.phase == VoicePhase.IDLE &&
            (session.state.status as? VoiceStatus.Problem)?.problem?.opensSettings == true
        if (session.state.phase != VoicePhase.RECORDING && !hinting) return false
        session.cancel()
        return true
    }

    fun settingsChanged() {
        if (!settings.enabled && session.state.phase != VoicePhase.IDLE) session.cancel()
    }

    private fun toggle(unpermitted: () -> Unit) {
        if (session.state.phase == VoicePhase.RECORDING) session.finish() else start(unpermitted)
    }

    private fun hold(unpermitted: () -> Unit) {
        if (session.state.phase != VoicePhase.RECORDING) start(unpermitted)
    }

    private fun explain() = session.refuse(VoiceProblem.PERMISSION_MISSING)

    private fun start(unpermitted: () -> Unit) {
        if (settings.undecided) {
            if (spaceTalks) session.refuse(VoiceProblem.NOT_SET_UP)
            return
        }
        when (val access = voiceAccess(context())) {
            VoiceAccess.Hidden -> Unit
            VoiceAccess.NeedPermission -> unpermitted()
            is VoiceAccess.Refused -> session.refuse(access.problem)
            is VoiceAccess.Allowed -> session.start(services.plan(access.polish))
        }
    }

    private fun context(): VoiceContext {
        val facts = editor()
        return VoiceContext(
            enabled = settings.enabled,
            password = facts.password,
            noLearning = facts.noLearning,
            composing = facts.composing,
            provider = settings.asrProvider,
            permission = permitted(),
            hasToken = services.hasToken(),
            hasEndpoint = services.hasEndpoint(),
            localReady = services.localReady(),
            consented = consented()
        )
    }
}

fun voicePanelModel(state: VoiceState, holding: Boolean, words: (Int) -> String): VoicePanelModel? {
    val status = state.status
    val problem = (status as? VoiceStatus.Problem)?.problem
    val message = status?.text(words) { describeRejection(words, it.reason, it.status, it.code) }
    val phase = when (state.phase) {
        VoicePhase.IDLE -> null
        VoicePhase.RECORDING -> words(if (holding) R.string.voice_slide_up_cancel else R.string.voice_listening)
        VoicePhase.RECOGNIZING -> words(R.string.voice_recognizing)
        VoicePhase.POLISHING -> words(R.string.voice_polishing)
    }
    val recording = state.phase == VoicePhase.RECORDING
    val actionable = problem?.opensSettings == true
    return VoicePanelModel(
        status = message ?: phase ?: return null,
        text = state.text,
        level = state.level,
        locked = state.locked,
        holding = holding && recording && !state.locked,
        showCancel = phase != null || actionable,
        showDone = recording,
        showSettings = actionable,
        cancelLabel = if (phase == null) R.string.voice_close else R.string.voice_cancel,
        settingsLabel = when (problem) {
            VoiceProblem.NOT_SET_UP -> R.string.voice_turn_on
            VoiceProblem.PERMISSION_MISSING -> R.string.voice_allow_microphone
            VoiceProblem.LOCAL_UNAVAILABLE -> R.string.voice_download_model
            else -> R.string.voice_open_settings
        }
    )
}
