package app.msime.android.home

import android.app.Activity
import android.content.Context
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import app.msime.android.R
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsActivity
import app.msime.android.settings.SettingsStore
import com.google.common.collect.ImmutableList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

private const val OFF = "本应用的键盘还没有启用，现在打字用不上它。"
private const val ENABLE = "去启用"
private const val ELSEWHERE = "已经启用，但现在用的是别的键盘。"
private const val SWITCH = "切换键盘"

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN", shadows = [PickerRecorder::class])
class SetupStatusTest {
    private val application = RuntimeEnvironment.getApplication()
    private val pages: List<Class<out Activity>> = listOf(SettingsActivity::class.java)

    @After
    fun forget() {
        PickerRecorder.shown = 0
    }

    private fun <T : Activity> open(page: Class<T>): ActivityController<T> {
        val controller = Robolectric.buildActivity(page).setup()
        ShadowLooper.idleMainLooper()
        return controller
    }

    private fun each(check: (Activity) -> Unit) = pages.forEach { check(open(it).get()) }

    @Test
    fun aKeyboardThatIsNotEnabledSaysSoAndLeadsToTheSystemList() = each { page ->
        assertTrue("${page.screen()}", page.screen().contains(OFF))
        assertFalse(page.screen().contains(ELSEWHERE))

        page.tap(ENABLE)

        assertEquals(Settings.ACTION_INPUT_METHOD_SETTINGS, shadowOf(page).nextStartedActivity?.action)
    }

    @Test
    fun anEnabledKeyboardThatIsNotCurrentLeadsToThePicker() {
        enableThisKeyboard()

        each { page ->
            assertTrue("${page.screen()}", page.screen().contains(ELSEWHERE))
            assertFalse(page.screen().contains(OFF))

            page.tap(SWITCH)
        }

        assertEquals(pages.size, PickerRecorder.shown)
    }

    private fun Activity.search() = findViewById<View>(R.id.settings_search).parent as View

    @Test
    fun theStatusStandsApartFromTheSearchBelowIt() {
        for (words in listOf(OFF, ELSEWHERE)) {
            each { page ->
                assertEquals(page.groupGap(), page.search().topOnPage - page.cardAround(words).bottomOnPage)
            }
            enableThisKeyboard()
        }
    }

    @Test
    fun aQuestionAboutTheNetworkStandsApartFromTheSearchToo() {
        val settings = SettingsStore(application)
        settings.setBool(SettingKeys.GeneralCandidateTranslations.STORAGE, true)
        settings.setString(SettingKeys.TranslationProvider.STORAGE, "custom")
        settings.setString(SettingKeys.CustomTranslationEndpoint.STORAGE, "https://translate.invalid/")

        each { page ->
            val question = page.cardAround(page.getString(R.string.consent_needed))
            assertEquals(page.groupGap(), page.search().topOnPage - question.bottomOnPage)
            assertEquals(page.groupGap(), question.topOnPage - page.cardAround(OFF).bottomOnPage)
        }
    }

    @Test
    fun aCurrentKeyboardShowsNoStatus() {
        enableThisKeyboard()
        selectThisKeyboard()

        each { page ->
            val words = page.screen()
            assertFalse("$words", words.any { it in listOf(OFF, ENABLE, ELSEWHERE, SWITCH) })
        }
    }

    @Test
    fun comingBackFromTheSystemListShowsTheNewState() = pages.forEach { type ->
        shadowOf(application.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .setEnabledInputMethodInfoList(ImmutableList.of())
        val controller = open(type)
        controller.pause().stop()

        enableThisKeyboard()
        controller.restart().start().resume()
        ShadowLooper.idleMainLooper()

        val words = controller.get().screen()
        assertTrue("$words", words.contains(ELSEWHERE) && !words.contains(OFF))
    }

    @Test
    fun closingThePickerShowsTheNewState() {
        enableThisKeyboard()

        pages.forEach { type ->
            Settings.Secure.putString(application.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "")
            val page = open(type).get()

            assertTrue("${page.screen()}", page.screen().contains(ELSEWHERE))

            selectThisKeyboard()
            page.onWindowFocusChanged(true)
            ShadowLooper.idleMainLooper()

            assertFalse("${page.screen()}", page.screen().contains(ELSEWHERE))
        }
    }
}
