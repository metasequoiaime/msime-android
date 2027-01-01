package app.msime.android.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.msime.android.settings.SettingKeys
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class ChineseUppercaseServiceTest {
    private fun ServiceHarness.faces(): List<String> {
        val view: View = keyboardView
        view.measure(
            View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        val drawn = ArrayList<String>()
        view.draw(object : Canvas(Bitmap.createBitmap(411, view.measuredHeight, Bitmap.Config.ARGB_8888)) {
            override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                drawn.add(text)
            }
        })
        return drawn
    }

    private fun ServiceHarness.assertCapitals(language: String, capitals: Boolean) {
        val faces = faces()
        val (shown, absent) = if (capitals) "Q" to "q" else "q" to "Q"
        assertTrue("$language $faces", shown in faces && absent !in faces)
    }

    @Test
    fun theLettersAreCapitalsWhileTheLanguageIsChineseOnly() {
        settingsPreferences().edit().putString(SettingKeys.AndroidLetterKeyCase.STORAGE, "upper_chinese").commit()
        val harness = ServiceHarness()
        harness.assertCapitals("中文", true)

        harness.pickLanguage("英文")
        harness.assertCapitals("英文", false)

        harness.pickLanguage("日文")
        harness.assertCapitals("日文", false)

        harness.pickLanguage("中文")
        harness.assertCapitals("中文", true)
    }
}
