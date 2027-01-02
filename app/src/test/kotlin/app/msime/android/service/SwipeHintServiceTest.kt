package app.msime.android.service

import android.text.InputType
import app.msime.android.persona.Fingers
import app.msime.android.settings.HomeHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val URI = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class SwipeHintServiceTest {
    private fun hintShown() = HomeHints(RuntimeEnvironment.getApplication()).showsSwipeHint()

    private fun ServiceHarness.fingers() = Fingers({ keyboardView })

    @Test
    fun aSymbolSwipedWithNothingBeingSpelledRetiresTheHint() {
        val keyboard = ServiceHarness()
        keyboard.fingers().tap("n")
        keyboard.fingers().tap("space")
        assertTrue(hintShown())

        keyboard.fingers().swipe("q", up = false)

        assertEquals("1", keyboard.committed.last())
        assertFalse(hintShown())
    }

    @Test
    fun aSymbolSwipedOnTheEnglishKeyboardRetiresTheHint() {
        val keyboard = ServiceHarness()
        keyboard.fingers().tap("lang")

        keyboard.fingers().swipe("q", up = false)

        assertEquals("1", keyboard.committed.last())
        assertFalse(hintShown())
    }

    @Test
    fun aSymbolSwipedWhileSpellingRetiresTheHint() {
        val keyboard = ServiceHarness(URI)
        repeat(3) { keyboard.fingers().tap("w") }
        assertTrue(keyboard.engine.composing())

        keyboard.fingers().swipe("a", up = false)

        assertEquals(listOf("www", "@"), keyboard.committed)
        assertFalse(hintShown())
    }

    @Test
    fun aSwipeWhileSpellingPutsTheHintAway() {
        val keyboard = ServiceHarness()
        keyboard.fingers().tap("n")

        keyboard.fingers().swipe("i", up = false)

        assertFalse(keyboard.engine.composing())
        assertFalse(hintShown())
    }
}
