/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.core.MsimeEngine
import app.msime.android.data.AppModeRepository
import app.msime.android.privacy.RecordPermit
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.choose
import app.msime.android.settings.read

class LanguageState(private val settings: SettingsStore, private val apps: AppModeRepository? = null) {
    var mode = MsimeEngine.MODE_CHINESE
        private set
    private var password = false
    private var unrecorded = false
    private var permit: RecordPermit? = null
    private var chosenHere: Int? = null
    private var app: String? = null
    private var plainHere: Boolean? = null

    val inPassword: Boolean
        get() = password && mode == MsimeEngine.MODE_ENGLISH

    val direct: Boolean
        get() = inPassword || (mode == MsimeEngine.MODE_ENGLISH && plain())

    fun adoptLegacyChoice() {
        if (settings.getBool(K_LEGACY_ADOPTED, false)) return
        val overridden = settings.raw().contains(SettingsStore.K_ENGLISH_MODE)
        if (overridden && native() == MsimeEngine.MODE_JAPANESE) settings.setBool(SettingsStore.K_ENGLISH_MODE, false)
        settings.setBool(K_LEGACY_ADOPTED, true)
    }

    fun enter(password: Boolean, restarting: Boolean, permit: RecordPermit?, app: String? = null) {
        val unrecorded = password || permit == null
        if (!(restarting && unrecorded && this.unrecorded && password == this.password)) {
            chosenHere = null
            plainHere = null
        }
        this.password = password
        this.unrecorded = unrecorded
        this.permit = permit
        this.app = app?.takeIf { it.isNotEmpty() }
        refresh()
    }

    fun refresh(): Int {
        mode = chosenHere ?: if (password) MsimeEngine.MODE_ENGLISH else saved()
        return mode
    }

    fun toggle(): Int = switch(plain = false)

    fun tapLanguageKey(): Int = switch(plain = true)

    private fun switch(plain: Boolean): Int {
        if (!password && switchesToJapanese()) return chooseNative(japanese = mode == MsimeEngine.MODE_CHINESE)
        return chooseEnglish(mode != MsimeEngine.MODE_ENGLISH, plain)
    }

    fun shows(language: Int): Boolean =
        language == mode && !(language == MsimeEngine.MODE_ENGLISH && direct && !inPassword)

    fun toEnglish(): Int = if (mode == MsimeEngine.MODE_ENGLISH) mode else chooseEnglish(true)

    fun choose(language: Int): Int = when {
        language == MsimeEngine.MODE_ENGLISH -> chooseEnglish(true)
        !password -> chooseNative(japanese = language == MsimeEngine.MODE_JAPANESE)
        language == MsimeEngine.MODE_CHINESE -> chooseEnglish(false)
        else -> mode
    }

    fun toggleEnglishCandidates(): Int? {
        if (password || mode == MsimeEngine.MODE_JAPANESE) return null
        return chooseEnglish(mode != MsimeEngine.MODE_ENGLISH)
    }

    fun toggleJapanese(): Int {
        if (password) return mode
        return chooseNative(japanese = mode != MsimeEngine.MODE_JAPANESE)
    }

    private fun chooseEnglish(english: Boolean, plain: Boolean = false): Int {
        mode = if (english) MsimeEngine.MODE_ENGLISH else native()
        if (password) {
            chosenHere = mode
            return mode
        }
        val recorded = recordedApp()
        val permitted = permit
        if (recorded == null) {
            settings.setBool(SettingsStore.K_ENGLISH_MODE, english)
            if (english) settings.setBool(K_PLAIN_ENGLISH, plain)
        } else if (permitted == null || unrecorded) {
            chosenHere = mode
            if (english) plainHere = plain
        } else {
            apps?.remember(permitted, recorded, english)
            if (english) settings.setBool(K_PLAIN_ENGLISH, plain)
        }
        return mode
    }

    private fun plain(): Boolean = settings.read(SettingKeys.AndroidLanguageKeyPlainEnglish) &&
        (plainHere ?: settings.getBool(K_PLAIN_ENGLISH, false))

    private fun chooseNative(japanese: Boolean): Int {
        settings.setBool(SettingKeys.InputMode.STORAGE, japanese)
        return chooseEnglish(false)
    }

    private fun switchesToJapanese(): Boolean =
        settings.choose(SettingKeys.KeybindingsLanguageSwitchTarget) == TARGET_CHINESE_JAPANESE

    private fun recordedApp(): String? {
        val scope = settings.choose(SettingKeys.InputImeModeScope)
        return app.takeIf { scope == SCOPE_APP && apps != null }
    }

    private fun defaultEnglish(): Boolean = settings.choose(SettingKeys.InputDefaultImeMode) == DEFAULT_ENGLISH

    private fun native(): Int = if (settings.read(SettingKeys.InputMode)) {
        MsimeEngine.MODE_JAPANESE
    } else {
        MsimeEngine.MODE_CHINESE
    }

    private fun saved(): Int {
        val recorded = recordedApp()
        val english = if (recorded == null) {
            settings.getBool(SettingsStore.K_ENGLISH_MODE, defaultEnglish())
        } else {
            apps?.english(recorded) ?: defaultEnglish()
        }
        return if (english) MsimeEngine.MODE_ENGLISH else native()
    }

    private companion object {
        const val K_LEGACY_ADOPTED = "language_choice_adopted"
        const val K_PLAIN_ENGLISH = "plain_english"
        const val SCOPE_APP = "app"
        const val DEFAULT_ENGLISH = "english"
        const val TARGET_CHINESE_JAPANESE = "chinese_japanese"
    }
}
