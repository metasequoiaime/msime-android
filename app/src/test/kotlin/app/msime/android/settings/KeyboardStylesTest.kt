package app.msime.android.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.os.Looper
import app.msime.android.settings.ui.StoredSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private val CLASSIC: Map<String, Any> = mapOf(
    "android.symbol_number_keys" to "separate",
    "android.key_corner_hints" to false,
    "android.letter_key_case" to "upper_chinese",
    "android.nine_key_letter_case" to "upper",
    "android.space_label" to false,
    "android.voice_key" to "toolbar",
    "android.toolbar_layout" to "free",
    "android.toolbar_order" to "menu,clipboard,emoji,phrases,trad,mic,hide",
    "android.candidate_bar_height" to 85,
    "android.key_letter_size" to 90,
    "android.key_label_size" to 100,
    "android.key_size" to 100
)

private val METASEQUOIA: Map<String, Any> = mapOf(
    "android.symbol_number_keys" to "combined",
    "android.key_corner_hints" to true,
    "android.letter_key_case" to "lower",
    "android.nine_key_letter_case" to "upper",
    "android.space_label" to true,
    "android.voice_key" to "space",
    "android.toolbar_layout" to "fixed",
    "android.toolbar_order" to "settings,translate,skin,clipboard",
    "android.candidate_bar_height" to 100,
    "android.key_letter_size" to 100,
    "android.key_label_size" to 100,
    "android.key_size" to 100
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardStylesTest {
    private val app: Context = RuntimeEnvironment.getApplication()
    private val store = SettingsStore(app)
    private val styles = KeyboardStyles(store)

    @Before
    fun fresh() {
        store.raw().edit().clear().commit()
    }

    private fun stored(): Map<String, Any?> = HashMap(store.raw().all)

    @Test
    fun anUntouchedKeyboardIsTheMetasequoiaStyle() {
        assertEquals(KeyboardStyle.METASEQUOIA, styles.current())
    }

    @Test
    fun applyingAStyleWritesEveryKeyOfItsColumnAndNothingElse() {
        store.raw().edit().putBoolean("android.key_border", false).putInt("android.key_radius", 11).commit()
        val others = stored()

        assertNotNull(styles.apply(KeyboardStyle.CLASSIC))
        assertEquals(others + CLASSIC, stored())
        assertEquals(KeyboardStyle.CLASSIC, styles.current())

        assertNotNull(styles.apply(KeyboardStyle.METASEQUOIA))
        assertEquals(others + METASEQUOIA, stored())
        assertEquals(KeyboardStyle.METASEQUOIA, styles.current())
    }

    @Test
    fun eachStylePreviewsExactlyTheValuesItWrites() {
        assertEquals(CLASSIC, KeyboardStyle.CLASSIC.values)
        assertEquals(METASEQUOIA, KeyboardStyle.METASEQUOIA.values)
    }

    @Test
    fun undoPutsBackWhatWasStoredAndForgetsWhatWasNot() {
        store.raw().edit()
            .putInt("android.key_size", 104)
            .putString("android.toolbar_order", "width,ai")
            .putBoolean("android.space_label", true)
            .putInt("android.key_radius", 11)
            .commit()
        val before = stored()

        styles.apply(KeyboardStyle.CLASSIC)!!.undo()

        assertEquals(before, stored())
    }

    @Test
    fun undoKeepsAValueWhoseTypeWasWrong() {
        store.raw().edit().putString("android.key_size", "big").commit()
        val before = stored()

        styles.apply(KeyboardStyle.CLASSIC)!!.undo()

        assertEquals(before, stored())
    }

    @Test
    fun theStyleAlreadyInUseIsNotAppliedAgain() {
        assertNull(styles.apply(KeyboardStyle.METASEQUOIA))
        assertEquals(emptyMap<String, Any>(), stored())
    }

    @Test
    fun changingOneSettingMakesItCustomAndChangingItBackIsRecognised() {
        for ((key, value) in CLASSIC) {
            styles.apply(KeyboardStyle.CLASSIC)
            val edit = store.raw().edit()
            when (value) {
                is Boolean -> edit.putBoolean(key, !value)
                is Int -> edit.putInt(key, value + 5)
                else -> edit.putString(key, METASEQUOIA.getValue(key).takeIf { it != value }?.toString() ?: "lower")
            }
            edit.commit()
            assertNull(key, styles.current())

            val back = store.raw().edit()
            when (value) {
                is Boolean -> back.putBoolean(key, value)
                is Int -> back.putInt(key, value)
                else -> back.putString(key, value.toString())
            }
            back.commit()
            assertEquals(key, KeyboardStyle.CLASSIC, styles.current())
        }
    }

    @Test
    fun aStoredValueNoChoiceAllowsReadsAsTheDefault() {
        store.raw().edit().putString("android.voice_key", "elsewhere").commit()
        assertEquals(KeyboardStyle.METASEQUOIA, styles.current())
    }

    @Test
    fun everyKeyOfAStyleIsInTheCatalogWithAValueItAccepts() {
        for (style in KeyboardStyle.entries) {
            for ((storage, value) in style.values) {
                val entry = SettingCatalog.entries.single { it.storage == storage }
                store.raw().edit().clear().commit()
                styles.apply(KeyboardStyle.CLASSIC)
                styles.apply(style)
                val read = StoredSettings.read(store.raw(), entry)
                val expected = when (value) {
                    is Int -> value.toLong()
                    is String -> if (entry.control is SettingControl.Selection) value.split(",") else value
                    else -> value
                }
                assertEquals(storage, expected, read)
            }
        }
    }

    @Test
    fun aStyleIsWrittenInASingleCommit() {
        var commits = 0
        val counting = object : ContextWrapper(app) {
            override fun getApplicationContext(): Context = this

            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences {
                val real = app.getSharedPreferences(name, mode)
                return object : SharedPreferences by real {
                    override fun edit(): SharedPreferences.Editor {
                        commits++
                        return real.edit()
                    }
                }
            }
        }
        val counted = KeyboardStyles(SettingsStore(counting))
        commits = 0

        val undo = counted.apply(KeyboardStyle.CLASSIC)!!
        assertEquals(1, commits)
        undo.undo()
        assertEquals(2, commits)
        assertTrue(stored().isEmpty())
    }

    @Test
    fun tryingBothStylesStillUndoesToWhereItStarted() {
        store.raw().edit().putInt("android.key_size", 104).putString("android.toolbar_order", "width,ai").commit()
        val before = stored()

        styles.apply(KeyboardStyle.CLASSIC)
        styles.apply(KeyboardStyle.METASEQUOIA)!!.undo()

        assertEquals(before, stored())
    }

    @Test
    fun aChangeMadeByHandAfterApplyingEndsTheUndoAndStartsOver() {
        var ended = 0
        val watching = styles.watch { ended++ }
        val classic = styles.apply(KeyboardStyle.CLASSIC)!!
        idle()
        assertEquals(0, ended)

        store.raw().edit().putInt("android.key_radius", 11).commit()
        idle()
        assertEquals(0, ended)
        store.raw().edit().putInt("android.key_letter_size", 120).commit()
        idle()
        assertEquals(1, ended)

        val changed = stored()
        classic.undo()
        assertEquals(changed, stored())

        styles.apply(KeyboardStyle.METASEQUOIA)!!.undo()
        assertEquals(changed, stored())
        watching.close()
    }

    @Test
    fun aChangeNobodyWatchedStillStartsOver() {
        styles.apply(KeyboardStyle.CLASSIC)
        store.raw().edit().putInt("android.key_letter_size", 120).commit()
        val changed = stored()

        styles.apply(KeyboardStyle.METASEQUOIA)!!.undo()

        assertEquals(changed, stored())
    }

    @Test
    fun leavingForgetsWhereItStarted() {
        styles.apply(KeyboardStyle.CLASSIC)
        styles.forget()
        val classic = stored()

        styles.apply(KeyboardStyle.METASEQUOIA)!!.undo()

        assertEquals(classic, stored())
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    @Test
    fun whatAPreviewWritesNeverReachesTheStoredSettings() {
        val preview = SettingsStore(PreviewSettingsContext(app, KeyboardStyle.CLASSIC.values))

        preview.setString(SettingKeys.AndroidVoiceKey.STORAGE, "space")
        preview.writeStyleValues(KeyboardStyle.CLASSIC.values)

        assertTrue(store.raw().all.toString(), store.raw().all.isEmpty())
    }
}
