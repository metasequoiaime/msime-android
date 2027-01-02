package app.msime.android.keyboard

import android.content.Context
import android.graphics.RectF
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SeparatorShiftSwipeTest {
    private val typed = mutableListOf<Pair<KeyAction, Int>>()

    private fun keyboard(direction: Int, spelling: KeySpelling): KeyboardView {
        RuntimeEnvironment.getApplication().getSharedPreferences("msime_settings", Context.MODE_PRIVATE)
            .edit().putInt("swipe_symbol_direction", direction).commit()
        return KeyboardView(RuntimeEnvironment.getApplication()).apply {
            setLayout(KeyboardLayout.QWERTY)
            setListener(object : KeyboardView.Listener {
                override fun onKey(key: KeyboardLayouts.Key, action: Int) {
                    typed.add(key.action to action)
                }

                override fun onHeightChanged() = Unit
            })
            setSpelling(spelling)
            measure(
                View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    private fun KeyboardView.shiftCell(): RectF {
        fun field(name: String): Any? = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(this)
        val rows = field("rows") as List<*>
        val rects = field("keyRects") as List<*>
        rows.forEachIndexed { r, row ->
            (row as List<*>).forEachIndexed { c, key ->
                if ((key as KeyboardLayouts.Key).action == KeyAction.Shift) return (rects[r] as List<*>)[c] as RectF
            }
        }
        error("no shift key")
    }

    private fun KeyboardView.touch(action: Int, dy: Float, dx: Float = 0f) {
        val cell = shiftCell()
        val event = MotionEvent.obtain(0, 0, action, cell.centerX() + dx, cell.centerY() + dy, 0)
        onTouchEvent(event)
        event.recycle()
    }

    private fun KeyboardView.swipe(dy: Float) {
        touch(MotionEvent.ACTION_DOWN, 0f)
        touch(MotionEvent.ACTION_MOVE, dy)
        touch(MotionEvent.ACTION_UP, dy)
    }

    private val composingFullPinyin = KeySpelling(composing = true, chinese = true, separates = true)

    @Test
    fun tapStillSeparates() {
        val keyboard = keyboard(1, composingFullPinyin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_UP, 0f)
        assertEquals(listOf<Pair<KeyAction, Int>>(KeyAction.Separator to KeyboardLayouts.ACTION_TAP), typed)
    }

    private fun assertSwipe(direction: Int, dy: Float, spelling: KeySpelling, expected: KeyAction, gesture: Int) {
        typed.clear()
        keyboard(direction, spelling).swipe(dy)
        assertEquals(listOf(expected to gesture), typed)
    }

    private val shuangpin = KeySpelling(composing = true, chinese = true)

    @Test
    fun aSwipeInTheSymbolDirectionCutsTheSpellingInEveryScheme() {
        for (spelling in listOf(composingFullPinyin, shuangpin, KeySpelling(composing = true))) {
            assertSwipe(1, 40f, spelling, KeyAction.Separator, KeyboardLayouts.ACTION_TAP)
            assertSwipe(2, -40f, spelling, KeyAction.Separator, KeyboardLayouts.ACTION_TAP)
        }
    }

    @Test
    fun aSwipeTheOtherWayTogglesShift() {
        for (spelling in listOf(composingFullPinyin, shuangpin, KeySpelling())) {
            assertSwipe(1, -40f, spelling, KeyAction.Shift, KeyboardLayouts.ACTION_SWIPE_UP)
            assertSwipe(2, 40f, spelling, KeyAction.Shift, KeyboardLayouts.ACTION_SWIPE_DOWN)
        }
    }

    @Test
    fun aSwipeWithNothingBeingSpelledTypesTheQuotePrintedOnTheKey() {
        assertSwipe(1, 40f, KeySpelling(), KeyAction.Direct('\''), KeyboardLayouts.ACTION_TAP)
    }

    @Test
    fun hidingTheMarkLeavesTheSwipeWorking() {
        RuntimeEnvironment.getApplication().getSharedPreferences("msime_settings", Context.MODE_PRIVATE)
            .edit().putBoolean("android.shift_corner_hint", false).commit()
        assertSwipe(1, 20f, shuangpin, KeyAction.Separator, KeyboardLayouts.ACTION_TAP)
    }

    @Test
    fun withSymbolSwipesOffShiftStaysShift() {
        assertSwipe(0, 40f, KeySpelling(), KeyAction.Shift, KeyboardLayouts.ACTION_SWIPE_DOWN)
    }

    @Test
    fun aSwipeTakenBackBeforeLiftingIsATap() {
        val keyboard = keyboard(1, shuangpin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_MOVE, 40f)
        keyboard.touch(MotionEvent.ACTION_MOVE, 2f)
        keyboard.touch(MotionEvent.ACTION_UP, 2f)
        assertEquals(listOf<Pair<KeyAction, Int>>(KeyAction.Shift to KeyboardLayouts.ACTION_TAP), typed)
    }

    @Test
    fun aShortOrSlantedSwipeStillCounts() {
        assertSwipe(1, 20f, shuangpin, KeyAction.Separator, KeyboardLayouts.ACTION_TAP)
        assertEquals(tapped(KeyAction.Separator), path(24f, across = 20f))
        assertEquals(tapped(KeyAction.Separator), path(20f, 15f))
    }

    @Test
    fun theOtherWayStillTakesALettersReach() {
        assertSwipe(1, -20f, composingFullPinyin, KeyAction.Separator, KeyboardLayouts.ACTION_TAP)
    }

    @Test
    fun aSwipeThatStopsShortDoesNothing() {
        for (spelling in listOf(composingFullPinyin, shuangpin, KeySpelling())) {
            keyboard(1, spelling).swipe(14f)
            keyboard(2, spelling).swipe(-14f)
        }
        assertEquals(emptyList<Pair<KeyAction, Int>>(), typed)
        assertEquals(emptyList<Pair<KeyAction, Int>>(), path(20f, across = 30f))
    }

    @Test
    fun aSwipeThatRestsOnTheWayIsNotAHold() {
        val keyboard = keyboard(1, shuangpin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_MOVE, 14f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        keyboard.touch(MotionEvent.ACTION_UP, 14f)
        assertEquals(emptyList<Pair<KeyAction, Int>>(), typed)
    }

    @Test
    fun aShortSwipeCutOffByTheNextKeyIsATap() {
        val keyboard = keyboard(1, shuangpin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_MOVE, 14f)
        keyboard.secondFingerDown(14f)
        assertEquals(tapped(KeyAction.Shift), typed)
    }

    private fun tapped(action: KeyAction): List<Pair<KeyAction, Int>> = listOf(action to KeyboardLayouts.ACTION_TAP)

    private fun path(vararg down: Float, across: Float = 0f): List<Pair<KeyAction, Int>> {
        typed.clear()
        val keyboard = keyboard(1, shuangpin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        down.forEach { keyboard.touch(MotionEvent.ACTION_MOVE, it, across) }
        keyboard.touch(MotionEvent.ACTION_UP, down.last(), across)
        return typed.toList()
    }

    @Test
    fun withSymbolSwipesOffADriftingTapIsStillATap() {
        assertSwipe(0, 14f, KeySpelling(), KeyAction.Shift, KeyboardLayouts.ACTION_TAP)
    }

    @Test
    fun offDirectionDoesNotToggleShift() {
        val keyboard = keyboard(0, composingFullPinyin)
        keyboard.swipe(40f)
        assertEquals(
            listOf<Pair<KeyAction, Int>>(KeyAction.Separator to KeyboardLayouts.ACTION_SWIPE_DOWN),
            typed
        )
    }

    @Test
    fun aLitShiftKeyActsAsShiftOnEveryGesture() {
        val keyboard = keyboard(1, composingFullPinyin)
        keyboard.setShiftActive(true)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_UP, 0f)
        keyboard.swipe(-40f)
        assertEquals(listOf(KeyAction.Shift, KeyAction.Shift), typed.map { it.first })
    }

    @Test
    fun aTapThatDriftsALittleStillSeparates() {
        val keyboard = keyboard(1, composingFullPinyin)
        keyboard.swipe(12f)
        assertEquals(listOf<Pair<KeyAction, Int>>(KeyAction.Separator to KeyboardLayouts.ACTION_TAP), typed)
    }

    @Test
    fun aSwipeCutShortByTheNextKeyStillSeparates() {
        val keyboard = keyboard(1, composingFullPinyin)
        keyboard.touch(MotionEvent.ACTION_DOWN, 0f)
        keyboard.touch(MotionEvent.ACTION_MOVE, 40f)
        keyboard.secondFingerDown(40f)
        assertEquals(listOf<Pair<KeyAction, Int>>(KeyAction.Separator to KeyboardLayouts.ACTION_TAP), typed)
    }

    private fun KeyboardView.secondFingerDown(dy: Float) {
        val cell = shiftCell()
        val fingers = listOf(cell.centerX() to cell.centerY() + dy, measuredWidth / 2f to cell.centerY())
        val properties = Array(2) { MotionEvent.PointerProperties().apply { id = it } }
        val points = Array(2) {
            MotionEvent.PointerCoords().apply {
                x = fingers[it].first
                y = fingers[it].second
                pressure = 1f
                size = 1f
            }
        }
        val action = MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        val event = MotionEvent.obtain(0, 50, action, 2, properties, points, 0, 0, 1f, 1f, 0, 0, 0, 0)
        onTouchEvent(event)
        event.recycle()
    }
}
