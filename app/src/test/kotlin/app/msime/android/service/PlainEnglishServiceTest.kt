/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import app.msime.android.R
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.settings.SettingsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h800dp-mdpi")
class PlainEnglishServiceTest {
    private fun english(plain: Boolean, keyboard: Int = SettingsStore.KEYBOARD_26): ServiceHarness {
        settingsPreferences().edit()
            .putBoolean("android.language_key_plain_english", plain)
            .putInt("keyboard_type", keyboard)
            .commit()
        return ServiceHarness().apply { press(KeyAction.Language) }
    }

    @Test
    fun lettersGoStraightIntoTheFieldWithTheSettingOn() {
        val harness = english(plain = true)
        harness.type("hi")
        assertEquals("hi", harness.committed.joinToString(""))
        assertFalse(harness.engine.composing())
    }

    @Test
    fun lettersAreSpelledForSuggestionsWithTheSettingOff() {
        val harness = english(plain = false)
        harness.type("hi")
        assertEquals("", harness.committed.joinToString(""))
        assertTrue(harness.engine.composing())
    }

    @Test
    fun aNineKeyKeyboardTurnsIntoLettersForPlainEnglish() {
        val harness = english(plain = true, keyboard = SettingsStore.KEYBOARD_9)
        harness.press(KeyAction.Letter('q'))
        assertEquals("q", harness.committed.joinToString(""))
        harness.press(KeyAction.Language)
        harness.press(KeyAction.Digit('6'))
        assertTrue(harness.engine.composing())
    }

    @Test
    fun aChineseMarkLockStillHoldsInPlainEnglish() {
        settingsPreferences().edit().putString("input.punctuation_lock", "chinese").commit()
        val harness = english(plain = true)
        harness.press(KeyAction.Punctuation(','))
        assertEquals("，", harness.committed.joinToString(""))
    }

    @Test
    fun holdingTheKeyAndPickingEnglishGoesBackToSuggestions() {
        val harness = english(plain = true)
        harness.press(KeyAction.Language, KeyboardLayouts.ACTION_LONG_PRESS)
        harness.choose(RuntimeEnvironment.getApplication().getString(R.string.language_english))
        harness.type("hi")
        assertTrue(harness.engine.composing())
    }
}
