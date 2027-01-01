package app.msime.android.home

import android.app.Activity
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.TextView
import app.msime.android.R
import app.msime.android.ime.ReleasedDataActivity
import app.msime.android.settings.upgradeRecords
import app.msime.android.upgrade.Category
import java.io.File
import org.junit.After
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

private const val VOICE_OFF = "kept_off:voice_input.voice_input@openai"

private const val CARD = "从旧版升级过来"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN")
class ReleasedNoticeTest {
    private val app = RuntimeEnvironment.getApplication()
    private val legacy = File(app.filesDir, "bootstrap")

    @Before
    fun ready() = selectThisKeyboard()

    @After
    fun tearDown() {
        legacy.deleteRecursively()
        upgradeRecords(app).edit().clear().commit()
    }

    private fun upgraded(vararg missing: String, failed: Category? = null) {
        File(legacy, "state").mkdirs()
        File(legacy, "state/preferences.json").writeText("""{"format_version":1,"revision":1,"preferences":{}}""")
        records(*missing, failed = failed)
    }

    private fun records(vararg missing: String, failed: Category? = null) {
        val editor = upgradeRecords(app).edit()
        for (category in Category.values()) editor.putBoolean("done_${category.name}", category != failed)
        if (failed != null) editor.putString("failed_${failed.name}", "IOException")
        editor.putStringSet("unsupported", missing.toSet()).commit()
    }

    private fun open() = openFromLauncher()

    private fun Activity.text(): String = screen().joinToString("\n")

    private fun Activity.card(): String = screen().firstOrNull { it.startsWith(CARD) }.orEmpty()

    private fun Activity.press(text: String) {
        var view: View = find(findViewById(android.R.id.content)) { text in it }!!
        while (!view.hasOnClickListeners()) view = view.parent as View
        view.performClick()
    }

    private fun find(view: View, matches: (String) -> Boolean): TextView? {
        if (view is TextView && matches(view.text.toString())) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { find(view.getChildAt(it), matches) }
    }

    @Test
    fun aSwitchThatStayedOffIsNamedAndTheCardOpensTheOldDataPage() {
        upgraded(VOICE_OFF)

        val home = open()

        assertTrue("语音输入" in home.card())
        home.press(CARD)
        assertEquals(
            ReleasedDataActivity::class.java.name,
            shadowOf(home).nextStartedActivity.resolveActivity(app.packageManager)?.className
        )
    }

    @Test
    fun theCardStandsApartFromWhatIsAboveAndBelowIt() {
        upgraded(VOICE_OFF)

        val home = open()

        val words = home.screen().first { it.startsWith(CARD) }
        val card = home.cardAround(words)
        val search = home.findViewById<View>(R.id.settings_search).parent as View
        assertEquals(home.groupGap(), card.topOnPage - (card.parent as View).topOnPage)
        assertEquals(home.groupGap(), search.topOnPage - card.bottomOnPage)
    }

    @Test
    fun theCardShowsBeforeTheKeyboardIsEnabled() {
        shadowOf(app.getSystemService(InputMethodManager::class.java)).setEnabledInputMethodInfoList(emptyList())
        Settings.Secure.putString(app.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "")
        upgraded(VOICE_OFF)

        val home = open()

        assertTrue("语音输入" in home.card())
        val notice = home.cardAround(home.screen().first { it.startsWith(CARD) })
        val status = home.cardAround("去启用")
        assertEquals(home.groupGap(), notice.topOnPage - status.bottomOnPage)
    }

    @Test
    fun dataThatDidNotComeOverIsNamed() {
        upgraded("looks", failed = Category.WORDS)

        val text = open().card()

        assertTrue("用户词" in text)
        assertTrue("主题与皮肤" in text)
    }

    @Test
    fun onlyThreeThingsAreNamed() {
        upgraded(VOICE_OFF, "looks", "account", "wordbooks:2", failed = Category.WORDS)

        val text = open().card()

        assertTrue("语音输入、用户词、" in text)
        assertTrue("等 5 项" in text)
    }

    @Test
    fun anUpgradeThatBroughtEverythingSaysNothing() {
        upgraded()

        assertEquals("", open().card())
    }

    @Test
    fun aFreshInstallNeverSeesTheCard() {
        records(VOICE_OFF)

        assertEquals("", open().card())
    }

    @Test
    fun aClosedCardStaysClosedWhenTheAppIsOpenedAgain() {
        upgraded(VOICE_OFF)
        val home = open()

        home.press("知道了")

        assertEquals("", home.card())
        assertEquals("", open().card())
    }

    @Test
    fun someoneWhoHasSeenTheOldDataPageIsNotToldAgain() {
        upgraded(VOICE_OFF)

        Robolectric.buildActivity(ReleasedDataActivity::class.java).setup()

        assertEquals("", open().card())
    }

    @Test
    @Config(qualifiers = "en")
    fun theCardUsesTheLanguageOfTheScreen() {
        upgraded(VOICE_OFF)

        assertTrue("Voice input" in open().screen().first { it.startsWith("Upgraded from the old version") })
    }
}
