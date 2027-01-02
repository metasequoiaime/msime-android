package app.msime.android.keyboard

import android.graphics.RectF
import android.media.AudioManager
import android.os.Looper
import android.os.Vibrator
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import app.msime.android.input.InputFeedbacks
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioManager
import org.robolectric.shadows.ShadowView

@Implements(AudioManager::class)
class SoundRecorder : ShadowAudioManager() {
    @Implementation
    fun playSoundEffect(effectType: Int, volume: Float) {
        played.add(effectType)
    }

    companion object {
        val played = mutableListOf<Int>()
    }
}

@Implements(View::class)
class HapticRecorder : ShadowView() {
    @Implementation
    fun performHapticFeedback(feedbackConstant: Int, flags: Int): Boolean {
        performed.add(feedbackConstant)
        return true
    }

    companion object {
        val performed = mutableListOf<Int>()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    qualifiers = "zh-rCN-w411dp-h800dp-mdpi",
    shadows = [SoundRecorder::class, HapticRecorder::class]
)
class KeyFeedbackTest {
    private companion object {
        const val VIBRATE_MS = 23
        const val VIBRATE_LONG_MS = 51
        const val LONG_PRESS_MS = 300L
        const val REPEATS_MS = 200L
        const val DELETE_STEP = 23f
        const val CELL = 12f
        const val BEFORE_CELLS = 17f
        const val PAUSE_MS = 100L
    }

    private val typed = mutableListOf<KeyAction>()
    private val gestures = mutableListOf<Int>()
    private var holdAnswered = false
    private var cursorMoves = true

    private val listener = object : KeyboardView.Listener {
        override fun onKey(key: KeyboardLayouts.Key, action: Int) {
            typed.add(key.action)
            gestures.add(action)
        }

        override fun onHeightChanged() = Unit

        override fun holdWasFelt() = holdAnswered

        override fun cursorMoved() = cursorMoves

        override fun movesCursor() = true
    }

    private val context = RuntimeEnvironment.getApplication()

    private fun vibratedFor() = shadowOf(context.getSystemService(Vibrator::class.java)).milliseconds

    @After
    fun forgetFeedback() {
        SoundRecorder.played.clear()
        HapticRecorder.performed.clear()
    }

    private fun keyboard(
        feedback: Int,
        haptic: Int = feedback,
        vibrateMs: Int = VIBRATE_MS,
        vibrateLongMs: Int = 0
    ): KeyboardView {
        val settings = SettingsStore(context)
        settings.setInt(SettingKeys.AndroidSoundMode.STORAGE, feedback)
        settings.setInt(SettingKeys.AndroidHapticMode.STORAGE, haptic)
        settings.setInt(SettingKeys.AndroidVibrateMs.STORAGE, vibrateMs)
        settings.setInt(SettingKeys.AndroidVibrateLongMs.STORAGE, vibrateLongMs)
        InputFeedbacks.init(context)
        return KeyboardView(context).apply {
            setLayout(KeyboardLayout.QWERTY)
            setListener(listener)
            measure(
                View.MeasureSpec.makeMeasureSpec(411, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    private fun KeyboardView.place(wanted: KeyAction): RectF {
        fun field(name: String): Any? = KeyboardView::class.java.getDeclaredField(name)
            .also { it.isAccessible = true }
            .get(this)
        val rows = field("rows") as List<*>
        val rects = field("keyRects") as List<*>
        rows.forEachIndexed { r, row ->
            (row as List<*>).forEachIndexed { c, key ->
                if ((key as KeyboardLayouts.Key).action == wanted) return (rects[r] as List<*>)[c] as RectF
            }
        }
        error("no key $wanted")
    }

    private fun KeyboardView.touch(action: Int, key: KeyAction) {
        val at = place(key)
        val event = MotionEvent.obtain(0, 0, action, at.centerX(), at.centerY(), 0)
        onTouchEvent(event)
        event.recycle()
    }

    private fun KeyboardView.moveFrom(key: KeyAction, dx: Float) {
        val at = place(key)
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_MOVE, at.centerX() + dx, at.centerY(), 0)
        onTouchEvent(event)
        event.recycle()
    }

    private fun KeyboardView.down(key: KeyAction) = touch(MotionEvent.ACTION_DOWN, key)

    private fun KeyboardView.up(key: KeyAction) = touch(MotionEvent.ACTION_UP, key)

    private fun KeyboardView.tap(key: KeyAction = KeyAction.Letter('g')) {
        down(key)
        up(key)
    }

    private fun hold(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    @Suppress("DEPRECATION")
    private fun systemSwitches(on: Boolean) {
        val value = if (on) 1 else 0
        Settings.System.putInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, value)
        Settings.System.putInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, value)
    }

    @Test
    fun pressingAKeyMakesASoundAndATap() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED)

        keyboard.tap()

        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), SoundRecorder.played)
        assertEquals(VIBRATE_MS.toLong(), vibratedFor())
    }

    @Test
    fun aHeldSpaceThatAnswersForItselfGetsNoLongPressVibration() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0, vibrateLongMs = VIBRATE_LONG_MS)
        holdAnswered = true

        keyboard.down(KeyAction.Space)
        hold(LONG_PRESS_MS + 1)

        assertEquals(0L, vibratedFor())
    }

    @Test
    fun aHeldSpaceThatDoesNotAnswerKeepsItsLongPressVibration() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0, vibrateLongMs = VIBRATE_LONG_MS)

        keyboard.down(KeyAction.Space)
        hold(LONG_PRESS_MS + 1)

        assertEquals(VIBRATE_LONG_MS.toLong(), vibratedFor())
    }

    @Test
    fun aKeyIsSilentAndStillWithFeedbackTurnedOff() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_DISABLED)

        keyboard.tap()

        assertEquals(emptyList<Int>(), SoundRecorder.played)
        assertEquals(0L, vibratedFor())
    }

    @Test
    fun aTapSoundsAndGivesTouchFeedbackOnPressAndNotOnRelease() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.tap()

        assertEquals(listOf(AudioManager.FX_KEYPRESS_STANDARD), SoundRecorder.played)
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), HapticRecorder.performed)
    }

    @Test
    fun aTapWithACustomDurationDoesNotVibrateAgainOnRelease() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED)
        val vibrator = shadowOf(context.getSystemService(Vibrator::class.java))

        keyboard.down(KeyAction.Letter('g'))
        hold(VIBRATE_MS + 1L)
        assertFalse(vibrator.isVibrating)
        keyboard.up(KeyAction.Letter('g'))

        assertFalse(vibrator.isVibrating)
    }

    @Test
    fun spaceDeleteAndEnterHaveTheirOwnSounds() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED)

        keyboard.tap(KeyAction.Space)
        keyboard.tap(KeyAction.Delete)
        keyboard.tap(KeyAction.Enter)

        assertEquals(
            listOf(
                AudioManager.FX_KEYPRESS_SPACEBAR,
                AudioManager.FX_KEYPRESS_DELETE,
                AudioManager.FX_KEYPRESS_RETURN
            ),
            SoundRecorder.played
        )
    }

    @Test
    fun theSoundSwitchLeavesTouchFeedbackAlone() {
        keyboard(SettingsStore.FEEDBACK_DISABLED, haptic = SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0).tap()

        assertEquals(emptyList<Int>(), SoundRecorder.played)
        assertEquals(1, HapticRecorder.performed.size)
    }

    @Test
    fun theTouchFeedbackSwitchLeavesSoundAlone() {
        keyboard(SettingsStore.FEEDBACK_ENABLED, haptic = SettingsStore.FEEDBACK_DISABLED).tap()

        assertEquals(1, SoundRecorder.played.size)
        assertEquals(emptyList<Int>(), HapticRecorder.performed)
        assertEquals(0L, vibratedFor())
    }

    @Test
    fun followingTheSystemIsSilentWhenTheSystemSwitchesAreOff() {
        systemSwitches(false)

        keyboard(SettingsStore.FEEDBACK_FOLLOW_SYSTEM).tap()

        assertEquals(emptyList<Int>(), SoundRecorder.played)
        assertEquals(0L, vibratedFor())
    }

    @Test
    fun followingTheSystemGivesFeedbackWhenTheSystemSwitchesAreOn() {
        systemSwitches(true)

        keyboard(SettingsStore.FEEDBACK_FOLLOW_SYSTEM, vibrateMs = 0).tap()

        assertEquals(1, SoundRecorder.played.size)
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), HapticRecorder.performed)
    }

    @Test
    fun aLongPressAddsOneLongPressFeedbackAndNoSecondSound() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.down(KeyAction.Letter('g'))
        hold(LONG_PRESS_MS)

        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.LONG_PRESS),
            HapticRecorder.performed
        )
        assertEquals(1, SoundRecorder.played.size)

        keyboard.up(KeyAction.Letter('g'))

        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.LONG_PRESS),
            HapticRecorder.performed
        )
    }

    @Test
    fun aLongPressVibratesForTheLongPressDuration() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateLongMs = VIBRATE_LONG_MS)

        keyboard.down(KeyAction.Letter('g'))
        hold(LONG_PRESS_MS)

        assertEquals(VIBRATE_LONG_MS.toLong(), vibratedFor())
    }

    @Test
    fun aRepeatingDeleteFeedsBackWhenRepeatingStartsAndNotOnEveryRepeat() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.down(KeyAction.Delete)
        hold(LONG_PRESS_MS + REPEATS_MS)

        assertTrue(typed.size >= 3)
        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.LONG_PRESS),
            HapticRecorder.performed
        )
        assertEquals(listOf(AudioManager.FX_KEYPRESS_DELETE), SoundRecorder.played)

        keyboard.up(KeyAction.Delete)

        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.LONG_PRESS),
            HapticRecorder.performed
        )
    }

    @Test
    fun longPressingAndRepeatingStaySilentAndStillWithFeedbackTurnedOff() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_DISABLED, vibrateLongMs = VIBRATE_LONG_MS)

        keyboard.down(KeyAction.Letter('g'))
        hold(LONG_PRESS_MS)
        keyboard.up(KeyAction.Letter('g'))
        keyboard.down(KeyAction.Delete)
        hold(LONG_PRESS_MS + REPEATS_MS)
        keyboard.up(KeyAction.Delete)

        assertEquals(emptyList<Int>(), SoundRecorder.played)
        assertEquals(emptyList<Int>(), HapticRecorder.performed)
        assertEquals(0L, vibratedFor())
    }

    @Test
    fun movingTheCursorThreeCellsTicksThreeTimes() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.down(KeyAction.Space)
        for (cell in 1..3) {
            hold(PAUSE_MS)
            keyboard.moveFrom(KeyAction.Space, BEFORE_CELLS + cell * CELL)
        }
        keyboard.up(KeyAction.Space)

        assertEquals(List(3) { KeyboardLayouts.ACTION_SWIPE_RIGHT }, gestures)
        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP) + List(3) { HapticFeedbackConstants.TEXT_HANDLE_MOVE },
            HapticRecorder.performed
        )
        assertEquals(listOf(AudioManager.FX_KEYPRESS_SPACEBAR), SoundRecorder.played)
    }

    @Test
    fun cellsCrossedAtOnceShareOneTick() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.down(KeyAction.Space)
        keyboard.moveFrom(KeyAction.Space, BEFORE_CELLS + 3 * CELL)

        assertEquals(3, gestures.size)
        assertEquals(
            listOf(HapticFeedbackConstants.KEYBOARD_TAP, HapticFeedbackConstants.TEXT_HANDLE_MOVE),
            HapticRecorder.performed
        )
    }

    @Test
    fun aCursorThatStayedGivesNoTickAndTheSlideIsStillNotASpace() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)
        cursorMoves = false

        keyboard.down(KeyAction.Space)
        keyboard.moveFrom(KeyAction.Space, BEFORE_CELLS + CELL)
        keyboard.up(KeyAction.Space)

        assertEquals(listOf(KeyboardLayouts.ACTION_SWIPE_RIGHT), gestures)
        assertEquals(listOf(HapticFeedbackConstants.KEYBOARD_TAP), HapticRecorder.performed)
    }

    @Test
    fun aCursorTickWithACustomDurationVibratesForTheShortDuration() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateLongMs = VIBRATE_LONG_MS)
        val vibrator = shadowOf(context.getSystemService(Vibrator::class.java))

        keyboard.down(KeyAction.Space)
        hold(PAUSE_MS)
        assertFalse(vibrator.isVibrating)
        keyboard.moveFrom(KeyAction.Space, BEFORE_CELLS + CELL)

        assertTrue(vibrator.isVibrating)
        assertEquals(VIBRATE_MS.toLong(), vibratedFor())
    }

    @Test
    fun swipingDeleteLeftTicksOnceHoweverFarAndBack() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_ENABLED, vibrateMs = 0)

        keyboard.down(KeyAction.Delete)
        for (cell in 1..3) keyboard.moveFrom(KeyAction.Delete, -cell * DELETE_STEP)
        keyboard.moveFrom(KeyAction.Delete, 0f)
        keyboard.up(KeyAction.Delete)

        assertEquals(List(2) { HapticFeedbackConstants.KEYBOARD_TAP }, HapticRecorder.performed)
        assertEquals(listOf(KeyboardLayouts.ACTION_SWIPE_LEFT), gestures)
        assertEquals(listOf(AudioManager.FX_KEYPRESS_DELETE), SoundRecorder.played)
    }

    @Test
    fun swipesGiveNoTouchFeedbackWithTheSwitchOff() {
        val keyboard = keyboard(SettingsStore.FEEDBACK_DISABLED)

        keyboard.down(KeyAction.Space)
        keyboard.moveFrom(KeyAction.Space, BEFORE_CELLS + 3 * CELL)
        keyboard.up(KeyAction.Space)
        keyboard.down(KeyAction.Delete)
        keyboard.moveFrom(KeyAction.Delete, -3 * DELETE_STEP)
        keyboard.up(KeyAction.Delete)

        assertEquals(emptyList<Int>(), HapticRecorder.performed)
        assertEquals(emptyList<Int>(), SoundRecorder.played)
        assertEquals(0L, vibratedFor())
    }
}
