package app.msime.android.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import app.msime.android.R
import app.msime.android.ime.VoiceHost
import app.msime.android.panels.ToolbarView
import app.msime.android.services.voice.FakeRecognizer
import app.msime.android.services.voice.RecordingPlan
import app.msime.android.services.voice.VoicePhase
import app.msime.android.services.voice.VoiceSession
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

private const val CLASSIC_ROW = "menu,clipboard,emoji,phrases,trad,mic,hide"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class ToolbarLayoutServiceTest {
    private fun ServiceHarness.restart() = service.onStartInputView(service.currentInputEditorInfo, false)

    private fun View.all(): List<View> {
        val group = this as? ViewGroup ?: return listOf(this)
        return listOf(this) + (0 until group.childCount).flatMap { group.getChildAt(it).all() }
    }

    private fun ServiceHarness.toolbar(): ToolbarView = rootView.findViewById(R.id.toolbar)

    private fun View.named() = contentDescription?.toString()?.substringBefore('，')?.removePrefix("工具栏上的")

    private fun ServiceHarness.buttons(): List<String> = toolbar().all().drop(1).sortedBy { it.left }
        .mapNotNull { it.named() }

    private fun set(layout: String, mic: String, tools: String) = settingsPreferences().edit()
        .putString(SettingKeys.AndroidToolbarLayout.STORAGE, layout)
        .putString(SettingKeys.AndroidVoiceKey.STORAGE, mic)
        .putString(SettingKeys.AndroidToolbarItems.STORAGE, tools)
        .commit()

    private fun stored() = ToolbarSettings(SettingsStore(application)).toolbarItems().joinToString(",")

    private fun ServiceHarness.layOut(width: Int = 411, height: Int = 800) {
        shadowOf(Looper.getMainLooper()).idle()
        rootView.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        rootView.layout(0, 0, rootView.measuredWidth, rootView.measuredHeight)
    }

    private fun ServiceHarness.centre(view: View): Pair<Float, Float> {
        var x = view.width / 2f
        var y = view.height / 2f
        var current = view
        while (current !== rootView) {
            x += current.x
            y += current.y
            current = current.parent as View
        }
        return x to y
    }

    private fun ServiceHarness.touch(action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        rootView.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun ServiceHarness.editor(): View = rootView.findViewById(R.id.toolbar_editor)

    private fun ServiceHarness.preview(): ViewGroup = (editor() as ViewGroup).getChildAt(0) as ViewGroup

    private fun ServiceHarness.previewed(): List<String> = preview().let { row ->
        (0 until row.childCount).map(row::getChildAt).sortedBy { it.x }.mapNotNull { it.named() }
    }

    private fun ServiceHarness.drag(name: String, onto: String) {
        val row = preview()
        fun cell(wanted: String) = (0 until row.childCount).map(row::getChildAt).single { it.named() == wanted }
        val (x, y) = centre(cell(name))
        val (to, _) = centre(cell(onto))
        touch(MotionEvent.ACTION_DOWN, x, y)
        touch(MotionEvent.ACTION_MOVE, (x + to) / 2f, y)
        touch(MotionEvent.ACTION_MOVE, to, y)
        touch(MotionEvent.ACTION_UP, to, y)
        layOut()
    }

    @Test
    fun aLayoutChangedWhileTheKeyboardLivesShowsOnReturn() {
        val harness = ServiceHarness()

        set("free", "toolbar", CLASSIC_ROW)
        harness.restart()
        harness.layOut()
        assertEquals(listOf("功能菜单", "剪贴板", "表情", "常用语", "简繁", "语音输入", "收起键盘"), harness.buttons())

        set("fixed", "space", CLASSIC_ROW)
        harness.restart()
        harness.layOut()
        assertEquals(listOf("表情", "剪贴板", "常用语", "简繁", "功能菜单", "收起键盘"), harness.buttons())
        assertEquals(CLASSIC_ROW, stored())
    }

    @Test
    fun draggingInTheKeyboardEditorMovesTheMicrophoneTheMenuAndTheHideButton() {
        set("free", "toolbar", CLASSIC_ROW)
        val harness = ServiceHarness()
        harness.layOut()
        harness.toolbar().all().first { it.named() == "剪贴板" }.performLongClick()
        harness.layOut()
        assertEquals(View.VISIBLE, harness.editor().visibility)
        assertEquals(listOf("功能菜单", "剪贴板", "表情", "常用语", "简繁", "语音输入", "收起键盘"), harness.previewed())

        harness.drag("语音输入", "功能菜单")
        assertEquals("mic,menu,clipboard,emoji,phrases,trad,hide", stored())

        harness.drag("收起键盘", "语音输入")
        assertEquals("hide,mic,menu,clipboard,emoji,phrases,trad", stored())

        harness.drag("功能菜单", "简繁")
        assertEquals("hide,mic,clipboard,emoji,phrases,trad,menu", stored())

        assertEquals(listOf("收起键盘", "语音输入", "剪贴板", "表情", "常用语", "简繁", "功能菜单"), harness.previewed())
        assertEquals(harness.previewed(), harness.buttons())
    }

    @Test
    fun theEditorLeavesOutAMicrophoneThatIsOnTheSpaceBarAndKeepsItsPlace() {
        set("free", "space", "menu,clipboard,mic,trad,hide")
        val harness = ServiceHarness()
        harness.layOut()
        harness.toolbar().all().first { it.named() == "剪贴板" }.performLongClick()
        harness.layOut()

        assertEquals(listOf("功能菜单", "剪贴板", "简繁", "收起键盘"), harness.previewed())
        harness.drag("简繁", "功能菜单")
        assertEquals("trad,menu,clipboard,mic,hide", stored())
    }

    private fun ServiceHarness.longPressATool() = toolbar().all().first { it.named() == "剪贴板" }.performLongClick()

    private fun ServiceHarness.openEditor() {
        layOut()
        longPressATool()
        layOut()
    }

    private fun Any.hidden(name: String): Any =
        javaClass.getDeclaredField(name).also { it.isAccessible = true }.get(this)!!

    private fun ServiceHarness.startTalking(): VoiceSession {
        val features = service.featureRegistry.hidden("features") as List<*>
        val session = features.filterIsInstance<VoiceHost>().single().hidden("session") as VoiceSession
        session.start(
            RecordingPlan(
                recognizer = FakeRecognizer(),
                polisher = null,
                streaming = false,
                inlinePreedit = false,
                maxBytes = null,
                startCue = false,
                endCue = false,
                startVibration = false
            )
        )
        return session
    }

    @Test
    fun theEditorStaysClosedWhileSpeechIsBeingHeard() {
        set("free", "toolbar", CLASSIC_ROW)
        settingsPreferences().edit().putBoolean(SettingKeys.VoiceInputVoiceInput.STORAGE, true).commit()
        val harness = ServiceHarness()
        harness.layOut()
        val session = harness.startTalking()

        harness.longPressATool()
        assertEquals(View.GONE, harness.editor().visibility)
        assertEquals(VoicePhase.RECORDING, session.state.phase)

        session.finish()
        harness.longPressATool()
        assertEquals(View.GONE, harness.editor().visibility)
        assertEquals(VoicePhase.RECOGNIZING, session.state.phase)

        session.cancel()
        harness.openEditor()
        assertEquals(View.VISIBLE, harness.editor().visibility)
    }

    @Test
    fun theKeyboardIsNotResizedWhileSpeechIsBeingHeard() {
        settingsPreferences().edit().putBoolean(SettingKeys.VoiceInputVoiceInput.STORAGE, true).commit()
        val harness = ServiceHarness()
        harness.layOut()
        val adjusting: View = harness.rootView.findViewById(R.id.keyboard_adjust)
        val session = harness.startTalking()

        harness.service.chrome.adjust.open()
        assertEquals(View.GONE, adjusting.visibility)
        assertEquals(VoicePhase.RECORDING, session.state.phase)

        session.cancel()
        harness.service.chrome.adjust.open()
        assertEquals(View.VISIBLE, adjusting.visibility)
    }

    private fun ServiceHarness.gridTap(name: String) {
        editor().all().single { it.isClickable && it.contentDescription == name }.performClick()
        layOut()
    }

    private class CircleRecorder(width: Int, height: Int) :
        Canvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)) {
        val circles = mutableListOf<Pair<Float, Float>>()

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            circles.add(cx to radius)
            super.drawCircle(cx, cy, radius, paint)
        }
    }

    @Test
    fun theKeyboardEditorPutsNoMinusOnTheMenuTheMicrophoneOrTheHideButton() {
        set("free", "toolbar", CLASSIC_ROW)
        val harness = ServiceHarness()
        harness.openEditor()
        val row = harness.preview()
        val canvas = CircleRecorder(row.width, row.height)

        row.draw(canvas)

        val cells = (0 until row.childCount).map(row::getChildAt)
        val badged = canvas.circles.filter { it.second == 7f }.map { (x, _) ->
            cells.single { kotlin.math.abs(it.left + it.width / 2f + 13f - x) < 1f }.named()
        }
        assertEquals(listOf("剪贴板", "表情", "常用语", "简繁"), badged)
    }

    @Test
    fun theKeyboardEditorTakesSixToolsBesideEmojiAndTheThreeButtons() {
        set("free", "toolbar", "menu,clipboard,phrases,trad,mic,hide")
        val harness = ServiceHarness()
        harness.openEditor()

        listOf("表情", "设置", "翻译", "皮肤").forEach { harness.gridTap(it) }
        val full = "menu,clipboard,phrases,trad,emoji,settings,translate,skin,mic,hide"
        assertEquals(full, stored())

        harness.gridTap("符号")

        assertEquals(full, stored())
        assertEquals("工具栏已满", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun aToolAddedInTheKeyboardUnderFixedEndsStandsBeforeTheHideButtonOnceTheRowIsFree() {
        set("fixed", "toolbar", CLASSIC_ROW)
        val harness = ServiceHarness()
        harness.openEditor()
        harness.gridTap("皮肤")

        settingsPreferences().edit().putString(SettingKeys.AndroidToolbarLayout.STORAGE, "free").commit()
        harness.restart()
        harness.layOut()

        assertEquals(
            listOf("功能菜单", "剪贴板", "表情", "常用语", "简繁", "皮肤", "语音输入", "收起键盘"),
            harness.buttons()
        )
    }

    private fun reachesEveryButton(width: Int, height: Int) {
        set("free", "toolbar", "menu,settings,trad,clipboard,skin,symbols,punct,emoji,mic,hide")
        val harness = ServiceHarness()
        harness.attach()
        harness.layOut(width, height)
        val toolbar = harness.toolbar()
        val buttons = (0 until toolbar.childCount).map(toolbar::getChildAt)

        assertTrue("$width ${buttons.size}", buttons.size >= 10)
        for (button in buttons) {
            val (x, y) = harness.centre(button)
            assertTrue("${button.named()} $x of $width", x > 0f && x < width)
            var reached = false
            button.setOnClickListener { reached = true }
            harness.touch(MotionEvent.ACTION_DOWN, x, y)
            harness.touch(MotionEvent.ACTION_UP, x, y)
            shadowOf(Looper.getMainLooper()).idle()
            if (button.named() != "语音输入") assertTrue("${button.named()} at $width", reached)
        }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
    fun aFullRowIsWithinReachOnANarrowPhone() = reachesEveryButton(320, 640)

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-mdpi")
    fun aFullRowIsWithinReachOneHanded() {
        settingsPreferences().edit().putString(SettingKeys.AndroidOneHanded.STORAGE, "right").commit()
        reachesEveryButton(320, 640)
    }

    @Test
    @Config(qualifiers = "zh-rCN-w800dp-h360dp-land-mdpi")
    fun aFullRowIsWithinReachSideways() = reachesEveryButton(800, 360)

    @Test
    fun theSummaryCountsWhatCanBeRemoved() {
        val settings = ToolbarSettings(SettingsStore(application))
        settingsPreferences().edit().putString(SettingKeys.AndroidToolbarItems.STORAGE, CLASSIC_ROW).commit()
        assertEquals(3, settings.placedTools())
        settingsPreferences().edit().putString(SettingKeys.AndroidToolbarLayout.STORAGE, "free").commit()
        assertEquals(4, settings.placedTools())
    }

    @Test
    fun turningOnTheFreeOrderKeepsTheEmojiButton() {
        val harness = ServiceHarness()
        settingsPreferences().edit().putString(SettingKeys.AndroidToolbarLayout.STORAGE, "free").commit()
        harness.restart()
        harness.layOut()

        assertEquals(listOf("功能菜单", "表情", "设置", "翻译", "皮肤", "剪贴板", "收起键盘"), harness.buttons())
    }

    @Test
    fun anEditInTheKeyboardAfterSwitchingLayoutsKeepsEveryStoredItem() {
        set("fixed", "space", CLASSIC_ROW)
        val harness = ServiceHarness()
        harness.layOut()
        harness.toolbar().all().first { it.named() == "剪贴板" }.performLongClick()
        harness.layOut()

        harness.drag("常用语", "剪贴板")

        assertEquals("menu,phrases,clipboard,emoji,trad,mic,hide", stored())
    }
}
