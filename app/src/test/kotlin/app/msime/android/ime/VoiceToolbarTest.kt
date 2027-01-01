package app.msime.android.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Looper
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.TextView
import app.msime.android.R
import app.msime.android.credentials.CredentialStore
import app.msime.android.credentials.CredentialVault
import app.msime.android.credentials.SecretCipher
import app.msime.android.keyboard.KeyPopup
import app.msime.android.net.FakeServer
import app.msime.android.net.NetFeature
import app.msime.android.net.save
import app.msime.android.panels.PopupLayer
import app.msime.android.panels.ToolStates
import app.msime.android.panels.ToolbarView
import app.msime.android.services.NetworkNotices
import app.msime.android.services.voice.CaptureEnd
import app.msime.android.services.voice.FakeRecorder
import app.msime.android.services.voice.FakeScheduler
import app.msime.android.services.voice.local.FakeInstalled
import app.msime.android.services.voice.local.FakeRuntime
import app.msime.android.services.voice.local.FakeStreamingModel
import app.msime.android.services.voice.local.LocalAsrModel
import app.msime.android.services.voice.local.LocalVoice
import app.msime.android.services.voice.local.QueuedExecutor
import app.msime.android.settings.AsrProvider
import app.msime.android.settings.PolishProvider
import app.msime.android.settings.SecretKeys
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.VoiceSettings
import app.msime.android.theme.ThemeManager
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class VoiceToolbarTest {
    private val application = RuntimeEnvironment.getApplication()
    private val context = ContextThemeWrapper(application, R.style.Theme_Msime)
    private val settings = SettingsStore(application)
    private val recorder = FakeRecorder()
    private val scheduler = FakeScheduler()
    private val info = EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT }
    private var composing = false
    private val committed = mutableListOf<String>()

    private val connection = Proxy.newProxyInstance(
        InputConnection::class.java.classLoader,
        arrayOf(InputConnection::class.java)
    ) { _, method, arguments ->
        if (method.name == "commitText") committed.add(arguments[0].toString())
        method.returnType == Boolean::class.javaPrimitiveType
    } as InputConnection

    private val plain = object : SecretCipher {
        override fun seal(plain: ByteArray, context: ByteArray) = plain.copyOf()

        override fun open(sealed: ByteArray, context: ByteArray) = sealed.copyOf()
    }
    private val credentials = CredentialStore(File(application.filesDir, "toolbar-credentials"), plain)

    private val runtime = FakeRuntime()
    private val work = QueuedExecutor()
    private val polishing = QueuedExecutor()

    private val host by lazy {
        VoiceHost(
            context = application,
            editor = EditorGateway({ connection }, { info }),
            info = { info },
            composing = { composing },
            closePanels = {},
            recorder = recorder,
            scheduler = scheduler,
            background = polishing,
            credentials = credentials,
            vault = CredentialVault(credentials),
            local = LocalVoice(runtime, FakeInstalled(LocalAsrModel.STREAMING.id), 8, work, FakeScheduler())
        )
    }

    private val root by lazy {
        LayoutInflater.from(context).inflate(R.layout.ime_input, null).also { host.attached(it) }
    }

    private val toolbar by lazy { root.findViewById<ToolbarView>(R.id.toolbar) }

    @Before
    fun micOnToolbar() {
        settings.raw().edit().clear().putString(SettingKeys.AndroidVoiceKey.STORAGE, "toolbar").commit()
    }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun visibleText(): List<String> = descendants(root)
        .filterIsInstance<TextView>()
        .filter { child -> generateSequence<View>(child) { it.parent as? View }.all { it.visibility == View.VISIBLE } }
        .map { it.text.toString() }
        .toList()

    private fun microphones(): List<View> = descendants(toolbar).filter { it.contentDescription == "语音输入" }.toList()

    private fun switchOn() {
        settings.setBool(SettingKeys.VoiceInputVoiceInput.STORAGE, true)
        VoiceSettings(settings).setAsrProvider(AsrProvider.OPENAI)
        credentials.save(SecretKeys.VoiceInputAsrTokenOpenai.KEY, "k", AsrProvider.OPENAI.endpoint)
        NetworkNotices(application).accept(NetworkNotices(application).offer(NetFeature.VOICE))
    }

    private fun allowMicrophone() = shadowOf(application).grantPermissions(android.Manifest.permission.RECORD_AUDIO)

    private fun layOut() {
        root.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
    }

    private fun startTyping() {
        root
        toolbar.show(emptyList(), 0, ToolStates())
        host.toolbarBuilt(toolbar)
        host.inputStarted(info, false)
        layOut()
        root.findViewById<app.msime.android.keyboard.KeyboardView>(R.id.keyboard_view)
            .setKeyPopup(KeyPopup(root.findViewById<PopupLayer>(R.id.popup_overlay)))
    }

    private fun View.send(action: Int, raised: Float = 0f) {
        val event = MotionEvent.obtain(0, 0, action, width / 2f, height / 2f - raised, 0)
        dispatchTouchEvent(event)
        event.recycle()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun tap() {
        val mic = microphones().single()
        mic.send(MotionEvent.ACTION_DOWN)
        mic.send(MotionEvent.ACTION_UP)
        idle()
    }

    private fun hold(): View {
        val mic = microphones().single()
        mic.send(MotionEvent.ACTION_DOWN)
        scheduler.advance(settings.longPressDelay().toLong())
        return mic
    }

    private fun recognizing() = "识别中" in visibleText()

    @Test
    fun theButtonShowsWhileVoiceIsOnOrUndecidedAndNeverInAPasswordFieldOrWhileComposing() {
        startTyping()
        assertEquals(1, microphones().size)

        settings.setBool(SettingKeys.VoiceInputVoiceInput.STORAGE, false)
        host.viewUpdated()
        assertEquals(0, microphones().size)

        switchOn()
        host.viewUpdated()
        assertEquals(1, microphones().size)

        composing = true
        host.viewUpdated()
        assertEquals(0, microphones().size)
        composing = false
        host.viewUpdated()
        assertEquals(1, microphones().size)

        info.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        host.inputStarted(info, false)
        assertEquals(0, microphones().size)
    }

    @Test
    fun aMicrophoneOnTheSpaceBarPutsNoneOnTheToolbar() {
        settings.setString(SettingKeys.AndroidVoiceKey.STORAGE, "space")
        switchOn()
        startTyping()
        assertEquals(0, microphones().size)
    }

    @Test
    fun tappingStartsARecordingThatNeedsNoHolding() {
        switchOn()
        allowMicrophone()
        startTyping()

        tap()

        assertEquals(1, recorder.captures.size)
        assertFalse(recorder.last.stopped)
        assertTrue("正在听" in visibleText())
    }

    @Test
    fun holdingRecordsAndLettingGoFinishes() {
        switchOn()
        allowMicrophone()
        startTyping()

        val mic = hold()
        assertEquals(1, recorder.captures.size)
        assertFalse(recorder.last.stopped)
        assertTrue(visibleText().toString(), application.getString(R.string.voice_slide_up_cancel) in visibleText())
        recorder.speak(1.0)
        mic.send(MotionEvent.ACTION_UP)
        idle()

        assertTrue(recorder.last.stopped)
        assertTrue(visibleText().toString(), recognizing())
    }

    @Test
    fun slidingUpWhileHoldingCancels() {
        switchOn()
        allowMicrophone()
        startTyping()

        val mic = hold()
        recorder.speak(1.0)
        mic.send(MotionEvent.ACTION_MOVE, raised = 60f)
        mic.send(MotionEvent.ACTION_UP, raised = 60f)
        idle()

        assertTrue(recorder.last.stopped)
        assertFalse(recognizing())
    }

    @Test
    fun theCancelWindowFollowsAThemeChangedWhileTheKeyboardLives() {
        switchOn()
        allowMicrophone()
        settings.setString(SettingKeys.AppearanceThemeMode.STORAGE, "light")
        startTyping()
        settings.setString(SettingKeys.AppearanceThemeMode.STORAGE, "dark")
        host.toolbarBuilt(toolbar)
        host.viewUpdated()

        hold().send(MotionEvent.ACTION_MOVE, raised = 20f)
        idle()
        layOut()

        val grounds = mutableListOf<Int>()
        root.findViewById<View>(R.id.popup_overlay).draw(
            object : Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)) {
                override fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint) {
                    grounds.add(paint.color)
                }
            }
        )
        assertEquals(listOf(ThemeManager.keyboardPalette(root.context).popupBackground), grounds)
    }

    @Test
    fun aHoldThatMovesAwayBeforeItCountsDoesNothing() {
        switchOn()
        allowMicrophone()
        startTyping()

        val mic = microphones().single()
        mic.send(MotionEvent.ACTION_DOWN)
        mic.send(MotionEvent.ACTION_MOVE, raised = 60f)
        scheduler.advance(settings.longPressDelay().toLong())
        mic.send(MotionEvent.ACTION_UP, raised = 60f)
        idle()

        assertTrue(recorder.captures.isEmpty())
    }

    @Test
    fun aTouchTheSystemTakesAwayCancels() {
        switchOn()
        allowMicrophone()
        startTyping()

        val mic = hold()
        recorder.speak(1.0)
        mic.send(MotionEvent.ACTION_CANCEL)
        idle()

        assertTrue(recorder.last.stopped)
        assertFalse(recognizing())
    }

    @Test
    fun beforeAnyChoiceATapSaysItIsNotSwitchedOnAboveTheKeys() {
        startTyping()

        tap()

        assertTrue(recorder.captures.isEmpty())
        assertTrue(visibleText().toString(), application.getString(R.string.voice_turn_on) in visibleText())
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.keyboard_view).visibility)
        assertFalse(panelCovers())
    }

    @Test
    fun withoutThePermissionTheSameHintAsTheSpaceBarIsShownAndNothingIsAsked() {
        switchOn()
        startTyping()

        tap()

        assertTrue(recorder.captures.isEmpty())
        assertTrue(visibleText().toString(), "允许录音" in visibleText())
        assertFalse(panelCovers())
        assertEquals(null, shadowOf(application).peekNextStartedActivity())
    }

    private fun switchOnLocal() {
        settings.setBool(SettingKeys.VoiceInputVoiceInput.STORAGE, true)
        allowMicrophone()
        startTyping()
    }

    private fun speakAndHear(words: String) {
        work.run()
        (runtime.models.single() as FakeStreamingModel).last.now = words
        recorder.speak(1.0)
        idle()
        work.run()
        idle()
    }

    private fun recognise() {
        recorder.end()
        idle()
        work.run()
        idle()
    }

    @Test
    fun aSecondTapFinishesTheRecording() {
        switchOnLocal()

        tap()
        speakAndHear("今天天气")
        tap()

        assertTrue(recorder.last.stopped)
        recognise()
        assertEquals(listOf("今天天气"), committed)
    }

    @Test
    fun tappingOrHoldingWhileTheLastSentenceIsStillBeingRecognisedDoesNothing() {
        switchOnLocal()
        tap()
        speakAndHear("今天天气")
        tap()
        assertTrue(visibleText().toString(), recognizing())

        tap()
        val mic = hold()
        mic.send(MotionEvent.ACTION_UP)
        idle()

        assertEquals(1, recorder.captures.size)
        assertTrue(visibleText().toString(), recognizing())
        recognise()
        assertEquals(listOf("今天天气"), committed)
    }

    private fun switchOnPolishing(server: FakeServer) {
        val address = "${server.url}/v1/chat/completions"
        VoiceSettings(settings).setPolishProvider(PolishProvider.DEEPSEEK)
        settings.setString(SettingKeys.VoiceInputPolishEndpoint.STORAGE, address)
        settings.setBool(SettingKeys.VoiceInputPolishText.STORAGE, true)
        credentials.save(SecretKeys.VoiceInputPolishTokenDeepseek.KEY, "p", address)
        NetworkNotices(application).accept(NetworkNotices(application).offer(NetFeature.VOICE))
        switchOnLocal()
    }

    @Test
    fun tappingOrHoldingWhileTheLastSentenceIsBeingPolishedDoesNothing() {
        val reply = """{"choices":[{"message":{"content":"今天天气。"}}]}"""
        FakeServer { it.respond(200, reply) }.use { server ->
            switchOnPolishing(server)
            val polishingNow = application.getString(R.string.voice_polishing)
            tap()
            speakAndHear("嗯今天天气")
            tap()
            recognise()
            assertTrue(visibleText().toString(), polishingNow in visibleText())

            tap()
            val mic = hold()
            mic.send(MotionEvent.ACTION_UP)
            idle()

            assertEquals(1, recorder.captures.size)
            assertTrue(visibleText().toString(), polishingNow in visibleText())
            polishing.run()
            idle()
            assertEquals(1, server.requests.size)
            assertEquals(listOf("今天天气。"), committed)
        }
    }

    @Test
    fun aResultThatArrivesWhileTheButtonIsHeldIsTypedOnRelease() {
        switchOnLocal()

        val mic = hold()
        speakAndHear("今天天气")
        recognise()
        assertEquals(emptyList<String>(), committed)

        mic.send(MotionEvent.ACTION_UP)
        idle()
        assertEquals(listOf("今天天气"), committed)
    }

    @Test
    fun aMicrophoneThatCannotOpenSaysSoAboveTheKeys() {
        switchOn()
        allowMicrophone()
        startTyping()
        val failed = application.getString(R.string.voice_capture_failed)

        tap()
        recorder.end(CaptureEnd.FAILED)
        idle()
        assertTrue(visibleText().toString(), failed in visibleText())
        assertFalse(panelCovers())

        host.inputStarted(info, false)
        val mic = hold()
        recorder.end(CaptureEnd.FAILED)
        idle()
        assertTrue(visibleText().toString(), failed in visibleText())
        assertFalse(panelCovers())
        mic.send(MotionEvent.ACTION_UP)
        idle()
        assertFalse(panelCovers())
    }

    private fun panelCovers() = descendants(root)
        .filterIsInstance<app.msime.android.panels.VoicePanelView>()
        .any { it.visibility == View.VISIBLE }
}
