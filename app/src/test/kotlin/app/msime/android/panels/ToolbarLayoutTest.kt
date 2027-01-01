package app.msime.android.panels

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import android.widget.ImageButton
import app.msime.android.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private val factory = listOf("settings", "translate", "skin", "clipboard")
private val classic = listOf("menu", "clipboard", "emoji", "phrases", "trad", "mic", "hide")
private val free = ToolbarRules(classic, 6, ToolbarLayout.FREE)
private val spaced = ToolbarRules(classic, 6, ToolbarLayout.FREE, microphoneListed = false)
private val fixed = ToolbarRules(factory, 6)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class ToolbarLayoutTest {
    private val context = RuntimeEnvironment.getApplication().apply { setTheme(R.style.Theme_Msime) }

    private fun order(ids: List<String>, rules: ToolbarRules) = ToolbarOrder.of(ids, rules)

    @Test
    fun aFreeRowGainsTheButtonsItLacksAtTheEndsItStartsWith() {
        assertEquals(listOf("menu", "emoji") + factory + listOf("mic", "hide"), order(factory, free).saved)
        assertEquals(listOf("menu", "emoji", "hide", "trad", "mic"), order(listOf("hide", "trad"), free).saved)
        assertEquals(listOf("trad", "menu", "mic", "hide"), order(listOf("trad", "menu"), free).saved)
        assertEquals(listOf("menu", "emoji", "mic", "hide"), order(emptyList(), free).ids)
    }

    @Test
    fun theEmojiButtonComesAlongUntilTheUserHasRemovedIt() {
        assertEquals(listOf("menu", "trad", "emoji", "mic", "hide"), order(listOf("trad", "emoji"), free).saved)
        val removed = order(factory, free).toggle(ToolbarTool.EMOJI)!!.saved
        assertEquals(listOf("menu") + factory + listOf("mic", "hide"), removed)
        assertEquals(removed, order(removed, free).saved)
    }

    @Test
    fun aToolPutBackWhereItWasChangesNothing() {
        val stored = listOf("clipboard", "emoji", "phrases", "trad")
        assertEquals(stored, order(stored, fixed).move(ToolbarTool.CLIPBOARD, 0).saved)
        val unlisted = listOf("menu", "mic", "clipboard", "trad", "hide")
        assertEquals(unlisted, order(unlisted, spaced).move(ToolbarTool.CLIPBOARD, 1).saved)
    }

    @Test
    fun theFixedRowIgnoresTheThreeButKeepsWhereTheyWere() {
        val stored = listOf("trad", "hide", "clipboard", "menu", "emoji", "mic")
        val shown = order(stored, fixed)

        assertEquals(listOf("trad", "clipboard"), shown.ids)
        assertEquals(stored, shown.saved)
        assertEquals(
            listOf("clipboard", "trad", "hide", "menu", "emoji", "mic"),
            shown.move(ToolbarTool.CLIPBOARD, 0).saved
        )
        assertEquals(stored, order(shown.saved, free).saved)
        assertEquals(factory, order(factory, fixed).saved)
    }

    @Test
    fun theThreeMoveAnywhereAndCannotBeRemoved() {
        val start = order(classic, free)
        for (tool in listOf(ToolbarTool.MENU, ToolbarTool.MIC, ToolbarTool.HIDE)) {
            assertEquals(classic, start.toggle(tool)!!.saved)
            assertEquals(false, tool in start.arrangeable)
            assertEquals(false, start.removable(tool))
            assertEquals(tool, start.move(tool, 2).tools[2])
            assertEquals(tool, start.move(tool, 0).tools.first())
            assertEquals(tool, start.move(tool, 99).tools.last())
        }
        assertTrue(start.removable(ToolbarTool.EMOJI))
        assertEquals(classic - "emoji", start.toggle(ToolbarTool.EMOJI)!!.saved)
    }

    @Test
    fun sixToolsFitBesideTheFourThatTakeNoPlace() {
        val full = order(listOf("settings", "trad", "clipboard", "skin", "symbols", "punct", "width", "emoji"), free)

        assertEquals(
            listOf("menu", "settings", "trad", "clipboard", "skin", "symbols", "punct", "emoji", "mic", "hide"),
            full.saved
        )
        assertNull(full.toggle(ToolbarTool.WIDTH))
        assertNotNull(full.toggle(ToolbarTool.EMOJI)!!.toggle(ToolbarTool.EMOJI))
    }

    @Test
    fun anAddedToolGoesBeforeTheButtonsThatCloseTheRow() {
        assertEquals(
            listOf("menu", "clipboard", "emoji", "phrases", "trad", "width", "mic", "hide"),
            order(classic, free).toggle(ToolbarTool.WIDTH)!!.saved
        )
        assertEquals(
            listOf("hide", "menu", "trad", "width", "mic"),
            order(listOf("hide", "menu", "trad", "mic"), free).toggle(ToolbarTool.WIDTH)!!.saved
        )
        assertEquals(factory + "width", order(factory, fixed).toggle(ToolbarTool.WIDTH)!!.saved)
    }

    @Test
    fun aToolAddedUnderFixedEndsStandsBeforeTheCloseButtonsOnceTheRowIsFree() {
        val added = order(classic, fixed).toggle(ToolbarTool.WIDTH)!!

        assertEquals(listOf("clipboard", "phrases", "trad", "width"), added.ids)
        assertEquals(
            listOf("menu", "clipboard", "emoji", "phrases", "trad", "width", "mic", "hide"),
            order(added.saved, free).saved
        )
        val dragged = listOf("menu", "mic", "hide", "clipboard")
        assertEquals(dragged + "width", order(dragged, fixed).toggle(ToolbarTool.WIDTH)!!.saved)
    }

    @Test
    fun anUnlistedMicrophoneKeepsItsPlace() {
        val hidden = order(listOf("menu", "clipboard", "mic", "trad", "hide"), spaced)

        assertEquals(listOf("menu", "clipboard", "trad", "hide"), hidden.ids)
        assertEquals(listOf("menu", "clipboard", "mic", "trad", "hide"), hidden.saved)
        assertEquals(listOf("trad", "menu", "clipboard", "mic", "hide"), hidden.move(ToolbarTool.TRAD, 0).saved)
        assertEquals(listOf("menu", "clipboard", "mic", "trad", "hide"), hidden.placed.map { it.id })
    }

    @Test
    fun restoringGivesTheDefaultOfTheLayoutInUse() {
        assertEquals(classic, order(listOf("width", "hide"), free).restored().saved)
        assertEquals(factory, order(listOf("width", "hide"), fixed).restored().saved)
    }

    private fun placed(toolbar: ToolbarView, width: Int = 411): List<View> {
        toolbar.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(40, View.MeasureSpec.EXACTLY)
        )
        toolbar.layout(0, 0, width, 40)
        return (0 until toolbar.childCount).map(toolbar::getChildAt).sortedBy { it.left }
    }

    private fun names(toolbar: ToolbarView) = placed(toolbar).map { it.contentDescription.toString() }

    private fun centres(toolbar: ToolbarView, width: Int) = placed(toolbar, width).map {
        it.left + it.paddingLeft + (it.width - it.paddingLeft - it.paddingRight) / 2f
    }

    private fun microphone() = ImageButton(context).apply { contentDescription = "语音输入" }

    private fun flag() = ImageButton(context).apply { contentDescription = "联网提示" }

    private fun tools(vararg ids: String) = ids.map { ToolbarTool.of(it)!! }

    @Test
    fun theFreeRowStandsInItsStoredOrderWithTheMicrophoneAtItsPlace() {
        val toolbar = ToolbarView(context)
        val row = tools("trad", "mic", "hide", "menu", "clipboard")
        toolbar.show(row, Color.BLACK, ToolStates(), ToolbarLayout.FREE)
        assertEquals(listOf("简繁", "收起键盘", "功能菜单", "剪贴板"), names(toolbar).map { it.substringBefore('，') })

        toolbar.microphone(microphone())
        assertEquals(
            listOf("简繁", "语音输入", "收起键盘", "功能菜单", "剪贴板"),
            names(toolbar).map { it.substringBefore('，') }
        )

        toolbar.flag(flag())
        assertEquals("联网提示", names(toolbar)[4])
        assertEquals("剪贴板", names(toolbar).last())
        assertEquals(row, toolbar.tools)
    }

    @Test
    fun theFreeRowSpreadsFromEdgeToEdge() {
        val toolbar = ToolbarView(context)
        toolbar.show(tools("menu", "clipboard", "hide"), Color.BLACK, ToolStates(), ToolbarLayout.FREE)
        assertEquals(listOf(23f, 205.5f, 388f), centres(toolbar, 411))

        toolbar.show(tools("hide"), Color.BLACK, ToolStates(), ToolbarLayout.FREE)
        assertEquals(listOf(23f), centres(toolbar, 411))
    }

    @Test
    fun everyButtonOfAFullRowIsOnScreenOnANarrowToolbar() {
        val toolbar = ToolbarView(context)
        toolbar.show(
            tools("menu", "settings", "trad", "clipboard", "skin", "symbols", "punct", "emoji", "mic", "hide"),
            Color.BLACK,
            ToolStates(),
            ToolbarLayout.FREE
        )
        toolbar.microphone(microphone())
        toolbar.flag(flag())
        for (width in listOf(411, 320, 262)) {
            val buttons = placed(toolbar, width)
            assertEquals(11, buttons.size)
            assertTrue(buttons.all { it.width >= (width - 46) / 10 && it.left >= 0 && it.right <= width })
            assertTrue(buttons.zipWithNext().all { (a, b) -> a.right <= b.left + 1 })
        }
    }

    @Test
    fun everyButtonButTheMicrophoneOpensTheEditorOnALongPress() {
        val toolbar = ToolbarView(context)
        var edits = 0
        val used = mutableListOf<String>()
        toolbar.listener = object : ToolbarView.Listener {
            override fun onMenu() {
                used.add("menu")
            }

            override fun onTool(tool: ToolbarTool) {
                used.add(tool.id)
            }

            override fun onEdit() {
                edits++
            }
        }
        toolbar.show(tools("menu", "emoji", "mic", "hide"), Color.BLACK, ToolStates(), ToolbarLayout.FREE)
        val mic = microphone()
        toolbar.microphone(mic)

        placed(toolbar).filter { it !== mic }.forEach {
            it.performClick()
            it.performLongClick()
        }

        assertEquals(listOf("menu", "emoji", "hide"), used)
        assertEquals(3, edits)
        assertEquals(false, mic.isLongClickable)
    }

    @Test
    fun theFreeMenuButtonWearsTheFourSquares() {
        val toolbar = ToolbarView(context)
        toolbar.show(tools("menu"), Color.BLACK, ToolStates(), ToolbarLayout.FREE)
        val free = (toolbar.getChildAt(0) as ImageButton).drawable
        assertEquals(R.drawable.ic_grid_4, shadowOf(free).createdFromResId)

        toolbar.show(emptyList(), Color.BLACK, ToolStates())
        val fixed = (toolbar.getChildAt(1) as ImageButton).drawable
        assertEquals(R.drawable.ic_material_more_horiz, shadowOf(fixed).createdFromResId)
    }

    private class LineRecorder : Canvas(Bitmap.createBitmap(411, 40, Bitmap.Config.ARGB_8888)) {
        val upright = mutableListOf<Float>()

        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
            if (startX == stopX && stopY - startY == 21f) upright.add(startX)
            super.drawLine(startX, startY, stopX, stopY, paint)
        }
    }

    private fun separators(layout: ToolbarLayout): Int {
        val toolbar = ToolbarView(context)
        toolbar.show(tools("menu", "clipboard", "trad", "hide"), Color.BLACK, ToolStates(), layout)
        toolbar.microphone(microphone())
        placed(toolbar)
        return LineRecorder().also(toolbar::draw).upright.size
    }

    @Test
    fun onlyTheRowWithFixedEndsDrawsTheUprightSeparator() {
        assertEquals(1, separators(ToolbarLayout.FIXED))
        assertEquals(0, separators(ToolbarLayout.FREE))
    }

    @Test
    fun theFixedRowKeepsItsEmojiMenuAndHideButtons() {
        val toolbar = ToolbarView(context)
        toolbar.show(listOf(ToolbarTool.CLIPBOARD), Color.BLACK, ToolStates())
        toolbar.microphone(microphone())

        assertEquals(listOf("表情", "剪贴板", "功能菜单", "语音输入", "收起键盘"), names(toolbar))
    }
}
