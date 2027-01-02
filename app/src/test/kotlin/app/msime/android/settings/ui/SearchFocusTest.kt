package app.msime.android.settings.ui

import android.graphics.Point
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import app.msime.android.R
import app.msime.android.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-420dpi")
class SearchFocusTest {
    private val home = Robolectric.buildActivity(SettingsActivity::class.java).setup().get().also { idle() }
    private val field = home.findViewById<EditText>(R.id.settings_search)
    private val keyboard = shadowOf(home.getSystemService(InputMethodManager::class.java))

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun middle(view: View): Point {
        val place = IntArray(2)
        view.getLocationOnScreen(place)
        return Point(place[0] + view.width / 2, place[1] + view.height / 2)
    }

    private fun send(action: Int, at: Point, dy: Int = 0, dx: Int = 0) {
        val event = MotionEvent.obtain(0, 0, action, (at.x + dx).toFloat(), (at.y + dy).toFloat(), 0)
        home.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun tap(at: Point) {
        send(MotionEvent.ACTION_DOWN, at)
        send(MotionEvent.ACTION_UP, at)
        idle()
    }

    private fun text(root: View, wanted: String): View? = when {
        root is TextView && root !is EditText && root.text.toString() == wanted -> root
        root is ViewGroup -> (0 until root.childCount).firstNotNullOfOrNull { text(root.getChildAt(it), wanted) }
        else -> null
    }

    private fun shown(wanted: String) = checkNotNull(text(home.findViewById(android.R.id.content), wanted))

    private fun focus() {
        tap(middle(field))
        assertTrue(field.hasFocus())
        home.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
        assertTrue(keyboard.isSoftInputVisible)
    }

    @Test
    fun tappingAnEmptyPlaceTakesTheFocusAndTheKeyboardAway() {
        focus()
        tap(middle(shown(home.getString(R.string.product_name))))
        assertFalse(field.hasFocus())
        assertFalse(keyboard.isSoftInputVisible)
    }

    @Test
    fun tappingARowStillOpensIt() {
        focus()
        tap(middle(shown(home.getString(R.string.design_page_helpcode))))
        assertFalse(field.hasFocus())
        assertNotNull(shadowOf(home).nextStartedActivity)
    }

    @Test
    fun theWordsStayWhenTheFocusLeaves() {
        focus()
        field.setText("长按震动时长")
        idle()
        tap(middle(shown(home.getString(R.string.product_name))))
        assertFalse(field.hasFocus())
        assertEquals("长按震动时长", field.text.toString())
    }

    @Test
    fun tappingTheSearchBarItselfKeepsTheFocus() {
        focus()
        tap(middle(field))
        val bar = field.parent as View
        tap(Point(middle(bar).x - bar.width / 2 + 4, middle(bar).y))
        assertTrue(field.hasFocus())
    }

    @Test
    fun aTapThatSlipsAlongARowOpensItAndTakesTheFocusAway() {
        focus()
        val row = middle(shown(home.getString(R.string.design_page_helpcode)))
        send(MotionEvent.ACTION_DOWN, row)
        send(MotionEvent.ACTION_MOVE, row, dx = 60)
        send(MotionEvent.ACTION_UP, row, dx = 60)
        idle()
        assertFalse(field.hasFocus())
        assertNotNull(shadowOf(home).nextStartedActivity)
    }

    @Test
    fun theBarPinnedToTheTopIsStillTheBar() {
        focus()
        val scroll = home.findViewById<View>(R.id.settings_scroll)
        scroll.scrollTo(0, 900)
        idle()
        assertTrue(scroll.scrollY > 0)
        tap(middle(field))
        assertTrue(field.hasFocus())
        tap(Point(middle(field).x, middle(field).y + 400))
        assertFalse(field.hasFocus())
    }

    @Test
    fun aSecondFingerIsNotATap() {
        focus()
        val row = middle(shown(home.getString(R.string.product_name)))
        send(MotionEvent.ACTION_DOWN, row)
        send(MotionEvent.ACTION_POINTER_DOWN, row)
        send(MotionEvent.ACTION_UP, row)
        idle()
        assertTrue(field.hasFocus())
    }

    @Test
    fun aResultOpensBeforeTheFocusLeaves() {
        focus()
        field.setText("长按震动时长")
        idle()
        var openedFocused: Boolean? = null
        val result = checkNotNull(
            generateSequence(shown("长按震动时长") as View?) { it.parent as? View }.firstOrNull { it.hasOnClickListeners() }
        )
        result.setOnClickListener { openedFocused = field.hasFocus() }
        tap(middle(result))
        assertEquals(true, openedFocused)
        assertFalse(field.hasFocus())
    }

    @Test
    fun scrollingTheListKeepsTheFocus() {
        focus()
        val row = middle(shown(home.getString(R.string.design_page_ai)))
        send(MotionEvent.ACTION_DOWN, row)
        for (raised in listOf(-60, -130, -200)) send(MotionEvent.ACTION_MOVE, row, dy = raised)
        send(MotionEvent.ACTION_UP, row, dy = -200)
        idle()
        assertTrue(field.hasFocus())
    }
}
