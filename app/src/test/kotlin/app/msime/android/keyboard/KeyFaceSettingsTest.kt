package app.msime.android.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import app.msime.android.R
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w390dp-h848dp-mdpi")
class KeyFaceSettingsTest {
    private val context = RuntimeEnvironment.getApplication().also { it.setTheme(R.style.Theme_Msime) }

    private fun store() = SettingsStore(context)

    private fun keyboard(
        layout: KeyboardLayout = KeyboardLayout.QWERTY,
        chinese: Boolean = true,
        prepare: KeyboardView.() -> Unit = {}
    ): KeyboardView {
        val view = KeyboardView(context)
        view.setLayout(layout)
        view.setLanguage("拼音", if (chinese) "中" else "En", chinese)
        view.prepare()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(390, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        return view
    }

    private fun KeyboardView.texts(): List<String> {
        val drawn = ArrayList<String>()
        draw(object : Canvas(Bitmap.createBitmap(390, measuredHeight, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        return drawn
    }

    private fun chineseUppercase() = store().setString(SettingKeys.AndroidLetterKeyCase.STORAGE, "upper_chinese")

    @Test
    fun chineseUppercasePrintsCapitalsInChineseOnly() {
        chineseUppercase()

        val chinese = keyboard().texts()
        assertTrue("$chinese", "Q" in chinese && "q" !in chinese)
        assertTrue("QW" in keyboard(KeyboardLayout.FOURTEEN_KEY).texts())
        assertTrue("WE" in keyboard(KeyboardLayout.EIGHTEEN_KEY).texts())

        val english = keyboard(chinese = false).texts()
        assertTrue("$english", "q" in english && "Q" !in english)
        assertTrue("qw" in keyboard(KeyboardLayout.FOURTEEN_KEY, chinese = false).texts())
    }

    @Test
    fun theLettersFollowALanguageSwitchOnTheSameKeyboard() {
        chineseUppercase()
        val view = keyboard()
        assertTrue("Q" in view.texts())

        view.setLanguage("English", "En", false)
        assertTrue("q" in view.texts())

        view.setLanguage("拼音", "中", true)
        assertTrue("Q" in view.texts())
    }

    @Test
    fun shiftPrintsCapitalsWhateverTheLanguage() {
        chineseUppercase()

        assertTrue("Q" in keyboard(chinese = false) { setShiftActive(true) }.texts())
        val grouped = keyboard(KeyboardLayout.FOURTEEN_KEY, chinese = false) { setShiftActive(true) }.texts()
        assertTrue("$grouped", "QW" in grouped)
    }

    private fun KeyboardView.microphone(): Rect? {
        var drawn: Rect? = null
        KeyboardView::class.java.getDeclaredField("iconMic").also { it.isAccessible = true }.set(
            this,
            object : ColorDrawable() {
                override fun draw(canvas: Canvas) {
                    drawn = copyBounds()
                }
            }
        )
        texts()
        return drawn
    }

    @Test
    fun theSchemeNameCanBeLeftOffTheSpaceBarAndIsStillSpoken() {
        store().setBool(SettingKeys.AndroidSpaceLabel.STORAGE, false)
        val view = keyboard { talksOnSpace = true }

        assertTrue("拼音" !in view.texts())
        val microphone = view.microphone()
        assertNotNull(microphone)
        assertEquals(390 / 2f, microphone!!.exactCenterX(), 40f)

        val spoken = view.accessibilityNodeProvider
        val names = (0..200).mapNotNull { spoken.createAccessibilityNodeInfo(it)?.contentDescription?.toString() }
        assertTrue("$names", names.any { "拼音" in it })
    }

    @Test
    fun aMicrophoneOnTheToolbarLeavesTheSpaceBarWithoutOneButStillTalking() {
        store().setString(SettingKeys.AndroidVoiceKey.STORAGE, "toolbar")
        val view = keyboard { talksOnSpace = true }

        assertNull(view.microphone())
        assertTrue("拼音" in view.texts())
        assertTrue(view.talksOnSpace)
    }
}
