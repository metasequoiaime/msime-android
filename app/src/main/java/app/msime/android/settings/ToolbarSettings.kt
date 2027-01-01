/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

import android.content.SharedPreferences
import org.json.JSONException
import org.json.JSONObject

class ToolbarSettings(private val store: SettingsStore) {
    fun candidateBarHeightPercent(): Int {
        val value = store.read(SettingKeys.AndroidCandidateBarHeight)
        return value.coerceIn(SettingKeys.AndroidCandidateBarHeight.MIN, SettingKeys.AndroidCandidateBarHeight.MAX)
    }

    fun setCandidateBarHeightPercent(percent: Int) =
        store.setInt(SettingKeys.AndroidCandidateBarHeight.STORAGE, percent)

    fun freeOrder(): Boolean = store.choose(SettingKeys.AndroidToolbarLayout) == FREE

    fun microphoneOnToolbar(): Boolean = store.voiceKeyOnToolbar()

    fun oneHanded(): String = store.choose(SettingKeys.AndroidOneHanded)

    fun setOneHanded(value: String) = store.setString(SettingKeys.AndroidOneHanded.STORAGE, value)

    fun traditional(): Boolean = store.read(SettingKeys.InputCharacterSet)

    fun chinesePunctuation(): Boolean =
        PunctuationLock.of(store).chinese(store.read(SettingKeys.AndroidChinesePunctuation))

    fun fullWidth(): Boolean = store.read(SettingKeys.AndroidFullWidth)

    fun watch(changed: () -> Unit): AutoCloseable {
        val shown = setOf(
            SettingKeys.AndroidToolbarItems.STORAGE,
            SettingKeys.AndroidToolbarLayout.STORAGE,
            SettingKeys.AndroidVoiceKey.STORAGE,
            SettingKeys.InputCharacterSet.STORAGE,
            SettingKeys.AndroidChinesePunctuation.STORAGE,
            SettingKeys.InputPunctuationLock.STORAGE,
            SettingKeys.AndroidFullWidth.STORAGE,
            SettingKeys.AndroidOneHanded.STORAGE
        )
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in shown) changed()
        }
        store.raw().registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { store.raw().unregisterOnSharedPreferenceChangeListener(listener) }
    }

    fun placedTools(): Int {
        val uncounted = if (freeOrder()) ALWAYS_SHOWN - "emoji" else ALWAYS_SHOWN
        return toolbarItems().toSet().intersect(SettingKeys.AndroidToolbarItems.ITEMS.toSet() - uncounted).size
    }

    fun toolbarItems(): List<String> {
        val value = store.getString(SettingKeys.AndroidToolbarItems.STORAGE, null)
            ?: return SettingKeys.AndroidToolbarItems.DEFAULT
        return value.split(SettingKeys.AndroidToolbarItems.SEPARATOR).filter { it.isNotEmpty() }
    }

    fun setToolbarItems(ids: List<String>) = store.setString(
        SettingKeys.AndroidToolbarItems.STORAGE,
        ids.joinToString(SettingKeys.AndroidToolbarItems.SEPARATOR)
    )

    fun pinyinSwipeSymbols(): Map<String, String> {
        val value = store.getString(SettingKeys.AndroidPinyinSwipeSymbols.STORAGE, null) ?: return emptyMap()
        val table = try {
            JSONObject(boundedJson(value))
        } catch (ignored: JSONException) {
            return emptyMap()
        }
        return SettingKeys.AndroidPinyinSwipeSymbols.KEYS.mapNotNull { key ->
            val symbol = table.opt(key) as? String ?: return@mapNotNull null
            val length = symbol.codePointCount(0, symbol.length)
            if (length > SettingKeys.AndroidPinyinSwipeSymbols.MAX_VALUE_LENGTH) null else key to symbol
        }.toMap()
    }

    fun setPinyinSwipeSymbols(symbols: Map<String, String>) = store.setString(
        SettingKeys.AndroidPinyinSwipeSymbols.STORAGE,
        JSONObject(symbols).toString()
    )

    companion object {
        private const val FREE = "free"
        val ALWAYS_SHOWN = setOf("emoji", "hide", "menu", "mic")
        val FREE_DEFAULT = listOf("menu", "clipboard", "emoji", "phrases", "trad", "mic", "hide")
    }
}
