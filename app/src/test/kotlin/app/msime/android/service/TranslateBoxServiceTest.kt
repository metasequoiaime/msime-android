/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.content.res.Configuration
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import app.msime.android.R
import app.msime.android.editor.Editors
import app.msime.android.editor.TextEditorModel
import app.msime.android.engine.prepareNextWords
import app.msime.android.ime.VoiceEditorTarget
import app.msime.android.ime.VoiceHost
import app.msime.android.keyboard.KeyAction
import app.msime.android.net.Exchange
import app.msime.android.net.FakeServer
import app.msime.android.net.NetFeature
import app.msime.android.services.NetworkNotices
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.time.Duration
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

private const val SPOKEN_FIELD = "输入要翻译的文字"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-mdpi")
class TranslateBoxServiceTest {
    private val answers = mapOf("你好" to "Hello", "你好世界" to "Hello world", "世界" to "World", "good" to "好")

    @Volatile
    private var status = 200

    private val server = FakeServer { answer(it) }
    private val settings = SettingsStore(application)

    private fun answer(exchange: Exchange) {
        val asked = JSONObject(exchange.request.body.decodeToString())
        val translation = answers[asked.getString("text")]
        exchange.respond(status, JSONObject().put("code", 200).put("data", translation).toString())
    }

    private val requests get() = server.requests.map { JSONObject(it.body.decodeToString()) }

    @Before
    fun ownServer() {
        settings.setString(SettingKeys.AndroidTranslateBoxProvider.STORAGE, "custom")
        settings.setString(SettingKeys.CustomTranslationEndpoint.STORAGE, "${server.url}/translate")
    }

    @After
    fun closeServer() = server.close()

    private fun agree() {
        settings.setBool(SettingKeys.AndroidTranslateBox.STORAGE, true)
        val notices = NetworkNotices(application)
        assertTrue(notices.accept(notices.offer(NetFeature.TYPED_TRANSLATION)))
    }

    private fun opened(initial: String = ""): ServiceHarness {
        agree()
        return ServiceHarness(Editors.direct(initial)).also { it.tapTranslate() }
    }

    private fun ServiceHarness.tapTranslate() = views(rootView.findViewById(R.id.toolbar))
        .first { it.contentDescription == application.getString(R.string.tool_translate) }
        .performClick()

    private fun ServiceHarness.views(from: View = rootView.findViewById(R.id.translate_box)): List<View> =
        listOf(from) +
            ((from as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }).orEmpty()

    private fun ServiceHarness.fieldOrNull() = views().filterIsInstance<EditText>().firstOrNull()?.takeIf {
        it.onScreen()
    }

    private fun View.onScreen() = generateSequence(this) { it.parent as? View }.all { it.visibility == View.VISIBLE }

    private val ServiceHarness.boxed: String? get() = fieldOrNull()?.text?.toString()

    private fun ServiceHarness.words() = views().filter {
        it.onScreen()
    }.filterIsInstance<TextView>().map { it.text.toString() }

    private fun ServiceHarness.tap(name: String) = views().first {
        it.onScreen() && (it.contentDescription == name || (it as? TextView)?.text?.toString() == name)
    }.performClick()

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun ServiceHarness.pick(pinyin: String) {
        type(pinyin)
        press(KeyAction.Space)
        idle()
    }

    private fun waitFor(what: () -> Boolean) {
        repeat(200) {
            if (what()) return
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            Thread.sleep(5)
        }
        assertTrue(what())
    }

    private fun ServiceHarness.waitForScreen(text: String) {
        waitFor { screen == text }
        assertEquals(text, screen)
    }

    @Test
    fun whatIsTypedIsTranslatedIntoTheApplication() {
        val keyboard = opened("> ")
        keyboard.pick("nihao")
        assertEquals("你好", keyboard.boxed)
        assertEquals("> ", keyboard.screen)
        keyboard.waitForScreen("> Hello")
        keyboard.pick("shijie")
        keyboard.waitForScreen("> Hello world")
        assertEquals("你好世界", keyboard.boxed)
        assertEquals("你好世界", requests.last().getString("text"))
        assertEquals("ZH" to "EN", requests.last().let { it.getString("source_lang") to it.getString("target_lang") })
    }

    @Test
    fun wordsSuggestedInTheBoxDoNotStayBehindWhenItCloses() {
        val keyboard = opened()
        val suggested = keyboard.rootView.findViewById<View>(R.id.next_words)
        waitFor { keyboard.engine.prepareNextWords("")?.close() != null }
        keyboard.pick("shengri")
        waitFor { suggested.visibility == View.VISIBLE }
        keyboard.tap("关闭翻译")
        assertEquals(View.GONE, suggested.visibility)
    }

    @Test
    fun spellingShowsInTheBoxAndIsNotTranslated() {
        val keyboard = opened()
        keyboard.type("nihao")
        waitFor { keyboard.boxed == "ni'hao" || keyboard.boxed == "nihao" }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals(View.GONE, keyboard.preeditChip.visibility)
        assertEquals("", keyboard.screen)
        assertEquals(0, server.requests.size)
    }

    @Test
    fun enterKeepsTheTranslationAndStartsTheNextSentence() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.press(KeyAction.Enter)
        assertEquals("", keyboard.boxed)
        keyboard.pick("shijie")
        keyboard.waitForScreen("HelloWorld")
    }

    @Test
    fun enterBeforeTheAnswerConfirmsWhenItArrives() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.press(KeyAction.Enter)
        assertEquals("你好", keyboard.boxed)
        waitFor { keyboard.boxed == "" }
        assertEquals("Hello", keyboard.screen)
    }

    @Test
    fun typingAfterEnterTakesTheConfirmationBack() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.press(KeyAction.Enter)
        keyboard.pick("shijie")
        keyboard.waitForScreen("Hello world")
        assertEquals("你好世界", keyboard.boxed)
    }

    @Test
    fun anEmptyBoxLeavesDeleteAndEnterToTheApplication() {
        val keyboard = opened("ab")
        keyboard.press(KeyAction.Delete)
        keyboard.press(KeyAction.Enter)
        assertEquals(listOf("key ${KeyEvent.KEYCODE_DEL}", "key ${KeyEvent.KEYCODE_ENTER}"), keyboard.edits)
    }

    @Test
    fun deletingTheSourceTakesTheTranslationAway() {
        val keyboard = opened("ab")
        keyboard.pick("nihao")
        keyboard.waitForScreen("abHello")
        repeat(2) { keyboard.press(KeyAction.Delete) }
        idle()
        assertEquals("", keyboard.boxed)
        assertEquals("ab", keyboard.screen)
    }

    @Test
    fun clearingEmptiesBothSides() {
        val keyboard = opened("ab")
        keyboard.pick("nihao")
        keyboard.waitForScreen("abHello")
        keyboard.tap("清空")
        assertEquals("", keyboard.boxed)
        assertEquals("ab", keyboard.screen)
    }

    @Test
    fun closingKeepsTheTranslationAndTypingGoesBackToTheApplication() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.tap("关闭翻译")
        assertNull(keyboard.boxed)
        keyboard.pick("shijie")
        assertEquals("Hello世界", keyboard.screen)
    }

    @Test
    fun theBackKeyClosesTheBox() {
        val keyboard = opened()
        assertTrue(
            keyboard.service.onKeyDown(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        )
        assertNull(keyboard.boxed)
    }

    @Test
    fun spellingUnderWayGoesToTheApplicationBeforeTheBoxOpens() {
        agree()
        val keyboard = ServiceHarness(Editors.direct())
        keyboard.type("ni")
        keyboard.tapTranslate()
        idle()
        assertEquals("ni", keyboard.screen)
        assertEquals("", keyboard.boxed)
    }

    @Test
    fun withoutConsentTheBoxExplainsAndNothingIsSent() {
        val keyboard = ServiceHarness(Editors.direct())
        keyboard.tapTranslate()
        assertNull(keyboard.boxed)
        assertTrue(keyboard.words().any { "127.0.0.1" in it })
        keyboard.pick("nihao")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertEquals("你好", keyboard.screen)
        assertEquals(0, server.connections.get())
        keyboard.tap("开启")
        assertTrue(settings.getBool(SettingKeys.AndroidTranslateBox.STORAGE, false))
        assertEquals("", keyboard.boxed)
        keyboard.pick("shijie")
        keyboard.waitForScreen("你好World")
    }

    @Test
    fun decliningLeavesEverythingOff() {
        val keyboard = ServiceHarness(Editors.direct())
        keyboard.tapTranslate()
        keyboard.tap("不用了")
        assertFalse(settings.getBool(SettingKeys.AndroidTranslateBox.STORAGE, false))
        assertFalse(NetworkNotices(application).agreed(NetFeature.TYPED_TRANSLATION))
        assertEquals(View.GONE, keyboard.rootView.findViewById<View>(R.id.translate_box).visibility)
    }

    @Test
    fun aServiceWithoutAnAddressLeadsToTheSettings() {
        settings.setString(SettingKeys.CustomTranslationEndpoint.STORAGE, "")
        val keyboard = ServiceHarness(Editors.direct())
        keyboard.tapTranslate()
        assertFalse("开启" in keyboard.words())
        keyboard.tap("去设置")
        val opened = shadowOf(keyboard.service).nextStartedActivity
        assertEquals("translation", opened.getStringExtra("design_page"))
    }

    @Test
    fun secretAndUnrecordedAndNumberFieldsOnlySayNo() {
        agree()
        val keyboard = ServiceHarness(Editors.direct())
        val text = InputType.TYPE_CLASS_TEXT
        val fields = listOf(
            text or InputType.TYPE_TEXT_VARIATION_PASSWORD to 0,
            text to EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
            InputType.TYPE_CLASS_NUMBER to 0,
            InputType.TYPE_NULL to 0
        )
        for ((type, options) in fields) {
            keyboard.enterField(type, options)
            keyboard.tapTranslate()
            assertNull("$type $options", keyboard.boxed)
            assertEquals("这个输入框里不能翻译", ShadowToast.getTextOfLatestToast())
        }
    }

    @Test
    fun anotherFieldClosesTheBox() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.enterField(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        assertNull(keyboard.boxed)
        assertEquals(0, server.requests.size)
    }

    private fun openedIn(field: TextEditorModel): ServiceHarness {
        agree()
        return ServiceHarness(field).also { it.tapTranslate() }
    }

    private fun ServiceHarness.restart(change: EditorInfo.() -> Unit = {}) {
        val info = service.currentInputEditorInfo.apply(change)
        service.onStartInput(info, true)
        service.onStartInputView(info, true)
    }

    private fun waitOut() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
        Thread.sleep(5)
    }

    @Test
    fun anotherFieldOfTheSamePageClosesTheBoxInsteadOfTakingTheTranslation() {
        val field = Editors.direct("a")
        val keyboard = openedIn(field)
        keyboard.pick("nihao")
        keyboard.waitForScreen("aHello")
        keyboard.pick("shijie")
        field.replace("b")
        keyboard.restart()
        assertNull(keyboard.boxed)
        waitOut()
        assertEquals("b", keyboard.screen)
        assertEquals(1, server.requests.size)
    }

    @Test
    fun anotherFieldBeforeAnyTranslationIsToldApartByWhatSurroundsTheCursor() {
        val field = Editors.direct("a")
        val keyboard = openedIn(field)
        keyboard.pick("nihao")
        field.replace("b")
        keyboard.restart()
        assertNull(keyboard.boxed)
        waitOut()
        assertEquals("b", keyboard.screen)
        assertEquals(0, server.requests.size)
    }

    @Test
    fun anotherEmptyFieldIsToldApartByItsHint() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.restart { hintText = "other" }
        assertNull(keyboard.boxed)
        waitOut()
        assertEquals("", keyboard.screen)
    }

    @Test
    fun sendingFromTheApplicationDoesNotCarryTheSourceIntoTheNextMessage() {
        val field = Editors.direct()
        val keyboard = openedIn(field)
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        field.replace("")
        keyboard.restart()
        waitOut()
        assertNull(keyboard.boxed)
        assertEquals("", keyboard.screen)
    }

    @Test
    fun sendingWithoutARestartDropsTheSourceStillWaiting() {
        val field = Editors.direct("a")
        val keyboard = openedIn(field)
        keyboard.pick("nihao")
        field.replace("")
        keyboard.reportCursor()
        waitOut()
        assertEquals("", keyboard.boxed)
        assertEquals("", keyboard.screen)
        assertEquals(0, server.requests.size)
    }

    @Test
    fun sendingAConfirmedTranslationLeavesTheEmptyBoxOpen() {
        val field = Editors.direct()
        val keyboard = openedIn(field)
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.press(KeyAction.Enter)
        field.replace("")
        keyboard.restart()
        assertEquals("", keyboard.boxed)
        keyboard.pick("shijie")
        keyboard.waitForScreen("World")
    }

    @Test
    fun aTranslationTheApplicationStoppedUnderliningIsStillReplacedWhole() {
        val keyboard = opened("a")
        keyboard.pick("nihao")
        keyboard.waitForScreen("aHello")
        keyboard.editorLetsGoOfComposing()
        keyboard.reportCursor()
        keyboard.pick("shijie")
        keyboard.waitForScreen("aHello world")
        keyboard.editorLetsGoOfComposing()
        keyboard.reportCursor()
        keyboard.tap("清空")
        assertEquals("a", keyboard.screen)
    }

    @Test
    fun speechStillBeingRecognisedDoesNotLandAcrossTheBoxsEdge() {
        agree()
        val keyboard = ServiceHarness(Editors.direct())
        val before = keyboard.voiceTarget()
        keyboard.tapTranslate()
        val inside = keyboard.voiceTarget()
        keyboard.tap("关闭翻译")
        assertEquals(3, setOf(before, inside, keyboard.voiceTarget()).size)
    }

    private fun ServiceHarness.voiceTarget(): Long? {
        val features = service.featureRegistry.javaClass.getDeclaredField("features").also { it.isAccessible = true }
            .get(service.featureRegistry) as List<*>
        val voice = features.filterIsInstance<VoiceHost>().single()
        val target = VoiceHost::class.java.getDeclaredField("target").also { it.isAccessible = true }.get(voice)
        return checkNotNull((target as VoiceEditorTarget).current())
    }

    @Test
    fun nothingIsSentAfterTheServiceIsGone() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.stop()
        waitOut()
        assertEquals(0, server.connections.get())
    }

    @Test
    fun theSourceIsKeptFromTheSpellChecker() = assertFalse(checkNotNull(opened().fieldOrNull()).isSuggestionsEnabled)

    @Test
    fun hidingTheKeyboardClosesTheBoxAndKeepsTheTranslation() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.service.onFinishInputView(false)
        assertNull(keyboard.boxed)
        assertEquals("Hello", keyboard.screen)
    }

    @Test
    fun aRestartOfTheSameFieldKeepsTheBoxAndReplacesTheTranslation() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.type("shi")
        val info = keyboard.service.currentInputEditorInfo
        keyboard.service.onStartInput(info, true)
        keyboard.service.onStartInputView(info, true)
        assertEquals("你好shi", keyboard.boxed)
        assertEquals("shi", keyboard.engine.raw())
        keyboard.type("jie")
        assertEquals("shijie", keyboard.engine.raw())
        keyboard.press(KeyAction.Space)
        assertEquals("你好世界", keyboard.boxed)
        keyboard.waitForScreen("Hello world")
        assertEquals("你好世界", keyboard.boxed)
    }

    @Test
    fun turningTheScreenKeepsTheSource() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        val turned = Configuration(keyboard.service.resources.configuration).also {
            it.orientation = Configuration.ORIENTATION_LANDSCAPE
            it.screenWidthDp = 891
            it.screenHeightDp = 411
        }
        keyboard.service.onConfigurationChanged(turned)
        idle()
        assertEquals("你好", keyboard.boxed)
        keyboard.pick("shijie")
        keyboard.waitForScreen("Hello world")
    }

    @Test
    fun movingTheCursorInTheApplicationKeepsTheTranslationWhereItIs() {
        val keyboard = opened("ab")
        keyboard.pick("nihao")
        keyboard.waitForScreen("abHello")
        keyboard.tapAt(0)
        assertEquals("", keyboard.boxed)
        keyboard.pick("shijie")
        keyboard.waitForScreen("WorldabHello")
    }

    @Test
    fun aFailureOffersARetryAndTypingStillWorks() {
        status = 500
        val keyboard = opened()
        keyboard.pick("nihao")
        waitFor { "重试" in keyboard.words() }
        assertEquals("", keyboard.screen)
        status = 200
        keyboard.tap("重试")
        keyboard.waitForScreen("Hello")
        assertFalse("重试" in keyboard.words())
    }

    @Test
    fun swappingTurnsTheTranslationIntoTheSource() {
        val keyboard = opened()
        keyboard.pick("nihao")
        keyboard.waitForScreen("Hello")
        keyboard.tap("互换两种语言")
        assertEquals("Hello", keyboard.boxed)
        assertEquals("en" to "zh", languages())
    }

    @Test
    fun choosingTheOtherSidesLanguageSwapsThem() {
        val keyboard = opened()
        keyboard.tap("英语")
        keyboard.choosePanel("中文")
        assertEquals("en" to "zh", languages().let { (from, to) -> (if (from == "auto") "en" else from) to to })
        keyboard.views().filterIsInstance<TextView>().first {
            it.contentDescription?.startsWith("源语言") == true
        }.performClick()
        keyboard.choosePanel("中文")
        assertEquals("zh" to "en", languages())
    }

    private fun languages() = settings.getString(SettingKeys.AndroidTranslateBoxSource.STORAGE, "auto") to
        settings.getString(SettingKeys.AndroidTranslateBoxTarget.STORAGE, "en")

    private fun ServiceHarness.choosePanel(name: String) {
        val label = views(menuPanel).filterIsInstance<TextView>().first { it.text.toString() == name }
        (label.parent as View).performClick()
    }

    @Test
    fun theFieldInTheBoxIsNamed() {
        val keyboard = opened()
        assertEquals(SPOKEN_FIELD, keyboard.fieldOrNull()?.hint?.toString())
    }

    @Test
    fun aHardwareKeyboardTypesIntoTheBoxToo() {
        val keyboard = opened("ab")
        for (code in listOf(
            KeyEvent.KEYCODE_N,
            KeyEvent.KEYCODE_I,
            KeyEvent.KEYCODE_H,
            KeyEvent.KEYCODE_A,
            KeyEvent.KEYCODE_O
        )) {
            assertTrue(keyboard.service.onKeyDown(code, KeyEvent(KeyEvent.ACTION_DOWN, code)))
        }
        keyboard.service.onKeyDown(KeyEvent.KEYCODE_SPACE, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SPACE))
        assertEquals("你好", keyboard.boxed)
        keyboard.service.onKeyDown(KeyEvent.KEYCODE_DEL, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
        assertEquals("你", keyboard.boxed)
        assertEquals("ab", keyboard.screen)
    }
}
