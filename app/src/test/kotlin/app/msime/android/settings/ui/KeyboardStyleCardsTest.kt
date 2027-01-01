package app.msime.android.settings.ui

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import app.msime.android.R
import app.msime.android.home.ToolbarSettingsActivity
import app.msime.android.keyboard.KeyboardView
import app.msime.android.panels.ToolbarView
import app.msime.android.settings.KeyboardStyle
import app.msime.android.settings.KeyboardStyles
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class KeyboardStyleCardsTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val store = SettingsStore(app)

    @Before
    fun fresh() {
        store.raw().edit().clear().commit()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun appearance(): SettingsActivity {
        val intent = Intent(app, SettingsActivity::class.java)
            .putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, "appearance")
        val screen = Robolectric.buildActivity(SettingsActivity::class.java, intent).setup().visible().get()
        idle()
        return screen
    }

    private fun seen(view: View): Sequence<View> = sequence {
        if (view.visibility != View.VISIBLE) return@sequence
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(seen(view.getChildAt(i)))
    }

    private fun SettingsActivity.texts() = seen(window.decorView).filterIsInstance<TextView>()
        .map { it.text.toString() }.toList()

    private fun SettingsActivity.classic(): View = findViewById(R.id.keyboard_style_classic)

    private fun SettingsActivity.metasequoia(): View = findViewById(R.id.keyboard_style_metasequoia)

    private fun SettingsActivity.chosen() = listOf(classic().isSelected, metasequoia().isSelected)

    private fun SettingsActivity.undo() {
        seen(window.decorView).filterIsInstance<TextView>().single { it.text.toString() == "撤销" }.performClick()
        idle()
    }

    @Test
    fun theStylesHeadThePageAndTheOneInUseIsMarked() {
        val screen = appearance()
        val content: ViewGroup = screen.findViewById(R.id.settings_content)
        val headers = (0 until content.childCount).map(content::getChildAt)
        val texts = seen(content).filterIsInstance<TextView>().map { it.text.toString() }.toList()

        assertTrue("$texts", texts.indexOf("键盘样式") in 0..1)
        assertTrue(headers.isNotEmpty())
        assertEquals("经典", screen.classic().contentDescription.toString())
        assertEquals("水杉", screen.metasequoia().contentDescription.toString())
        assertEquals(listOf(false, true), screen.chosen())
        assertFalse("自定义" in screen.texts())
    }

    @Test
    fun choosingAStyleWritesItAndOffersToPutItBack() {
        store.setInt(SettingKeys.AndroidKeySize.STORAGE, 104)
        val before = HashMap(store.raw().all)
        val screen = appearance()
        assertTrue("自定义" in screen.texts())
        assertEquals(listOf(false, false), screen.chosen())

        screen.classic().performClick()
        idle()

        assertEquals(KeyboardStyle.CLASSIC, KeyboardStyles(store).current())
        assertEquals(listOf(true, false), screen.chosen())
        assertFalse("自定义" in screen.texts())
        assertTrue("中文大写" in screen.texts())

        screen.undo()
        assertFalse("中文大写" in screen.texts())

        assertEquals(before, HashMap(store.raw().all))
        assertEquals(listOf(false, false), screen.chosen())
        assertTrue("自定义" in screen.texts())
    }

    @Test
    fun choosingTheStyleInUseDoesNothing() {
        val screen = appearance()

        screen.metasequoia().performClick()
        idle()

        assertTrue(store.raw().all.isEmpty())
        assertFalse("撤销" in screen.texts())
    }

    @Test
    fun aSettingChangedOnThePageTurnsTheStyleIntoCustom() {
        val screen = appearance()
        val row: ViewGroup = screen.findViewById<ViewGroup>(R.id.settings_content)
            .findViewWithTag(SettingKeys.AndroidSpaceLabel.KEY)
        seen(row).first { it is android.widget.CompoundButton }.performClick()
        idle()

        assertEquals(listOf(false, false), screen.chosen())
        assertTrue("自定义" in screen.texts())
    }

    @Test
    fun eachCardDrawsARealKeyboardInItsOwnStyle() {
        val screen = appearance()
        val classic = seen(screen.classic()).toList()
        val metasequoia = seen(screen.metasequoia()).toList()

        assertEquals(1, classic.count { it is KeyboardView })
        val leading = classic.filterIsInstance<ToolbarView>().single()
        val trailing = metasequoia.filterIsInstance<ToolbarView>().single()
        fun names(toolbar: ToolbarView) = (0 until toolbar.childCount)
            .map { toolbar.getChildAt(it).contentDescription.toString() }
        assertEquals(listOf("功能菜单", "剪贴板", "表情", "常用语"), names(leading).take(4))
        assertEquals(listOf("语音输入", "收起键盘"), names(leading).takeLast(2))
        assertEquals("表情", names(trailing).first())
        assertFalse("语音输入" in names(trailing))
        assertTrue(store.raw().all.isEmpty())
    }

    @Test
    fun bothCardsShowTheirKeyboardAfterTheRowEvensTheirHeights() {
        val screen = appearance()
        val root = screen.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 1080, 2340)
        for (card in listOf(screen.classic(), screen.metasequoia())) {
            val thumbnail = seen(card).single { it is SettingsPreview }
            assertTrue("${card.contentDescription} ${thumbnail.height}", thumbnail.height > thumbnail.width / 2)
        }
    }

    private fun SettingsActivity.offersUndo() = "撤销" in texts()

    private fun SettingsActivity.flip(key: String) {
        val row: ViewGroup = findViewById<ViewGroup>(R.id.settings_content).findViewWithTag(key)
        seen(row).first { it is android.widget.CompoundButton }.performClick()
        idle()
    }

    @Test
    fun aRowChangedAfterApplyingTakesTheUndoAway() {
        val screen = appearance()
        screen.classic().performClick()
        idle()
        assertTrue(screen.offersUndo())

        screen.flip(SettingKeys.AndroidSpaceLabel.KEY)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))

        assertFalse(screen.offersUndo())
    }

    @Test
    fun tryingBothCardsThenUndoingReturnsToTheArrangementBefore() {
        store.setInt(SettingKeys.AndroidKeySize.STORAGE, 104)
        val before = HashMap(store.raw().all)
        val screen = appearance()

        screen.classic().performClick()
        idle()
        screen.metasequoia().performClick()
        idle()
        screen.undo()

        assertEquals(before, HashMap(store.raw().all))
    }

    @Test
    fun leavingThePageForgetsTheUndo() {
        val controller = Robolectric.buildActivity(
            SettingsActivity::class.java,
            Intent(app, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_DESIGN_PAGE, "appearance")
        ).setup().visible()
        idle()
        val screen = controller.get()
        screen.classic().performClick()
        idle()

        controller.pause().stop().restart().start().resume()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        assertFalse(screen.offersUndo())

        val left = HashMap(store.raw().all)
        screen.metasequoia().performClick()
        idle()
        screen.undo()
        assertEquals(left, HashMap(store.raw().all))
    }

    @Test
    fun bothNamesStandOnOneLine() {
        val screen = appearance()
        val root = screen.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 1080, 2340)
        val tops = listOf(screen.classic(), screen.metasequoia()).map { card ->
            val name = seen(card).filterIsInstance<TextView>()
                .single { it.text.toString() == card.contentDescription.toString() }
            IntArray(2).also(name::getLocationInWindow)[1]
        }
        assertEquals(tops[0], tops[1])
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h640dp-xhdpi", fontScale = 2f)
    fun theNamesAreWholeOnANarrowScreenWithLargeText() {
        val screen = appearance()
        val root = screen.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(640, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, 640, 1280)
        for (card in listOf(screen.classic(), screen.metasequoia())) {
            val name = seen(card).filterIsInstance<TextView>()
                .single { it.text.toString() == card.contentDescription.toString() }
            val layout = name.layout
            assertTrue(name.text.toString(), (0 until layout.lineCount).sumOf { layout.getEllipsisCount(it) } == 0)
            assertEquals(name.text.length, layout.getLineEnd(layout.lineCount - 1))
            assertTrue(name.width > 0 && name.height >= layout.height)
        }
    }

    @Test
    fun theToolbarPageChangesTheMicrophonePlaceAndTheMenuPlace() {
        val screen = Robolectric.buildActivity(ToolbarSettingsActivity::class.java).setup().get()
        idle()
        val tags = seen(screen.window.decorView).mapNotNull { it.tag as? String }.toList()

        assertTrue("$tags", SettingKeys.AndroidVoiceKey.KEY in tags)
        assertTrue("$tags", SettingKeys.AndroidToolbarLayout.KEY in tags)
    }
}
