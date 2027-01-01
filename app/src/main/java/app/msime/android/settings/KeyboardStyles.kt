/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

import android.content.SharedPreferences
import app.msime.android.R

private class StyleItem(val storage: String, val value: Any, val effective: (SettingsStore) -> Any)

private fun flag(setting: BooleanSetting, value: Boolean) = StyleItem(setting.storage, value) { it.read(setting) }

private fun choice(setting: ChoiceSetting, value: String) = StyleItem(setting.storage, value) { it.choose(setting) }

private fun number(setting: IntSetting, value: Int) = StyleItem(setting.storage, value) { it.read(setting) }

private fun tools(ids: List<String>): StyleItem {
    val setting = SettingKeys.AndroidToolbarItems
    return StyleItem(setting.STORAGE, ids.joinToString(setting.SEPARATOR)) { store ->
        store.getString(setting.STORAGE, null) ?: setting.DEFAULT.joinToString(setting.SEPARATOR)
    }
}

enum class KeyboardStyle(val title: Int, private val items: List<StyleItem>) {
    CLASSIC(
        R.string.keyboard_style_classic,
        listOf(
            choice(SettingKeys.AndroidSymbolNumberKeys, "separate"),
            flag(SettingKeys.AndroidKeyCornerHints, false),
            choice(SettingKeys.AndroidLetterKeyCase, "upper_chinese"),
            choice(SettingKeys.AndroidNineKeyLetterCase, "upper"),
            flag(SettingKeys.AndroidSpaceLabel, false),
            choice(SettingKeys.AndroidVoiceKey, "toolbar"),
            choice(SettingKeys.AndroidToolbarLayout, "free"),
            tools(ToolbarSettings.FREE_DEFAULT),
            number(SettingKeys.AndroidCandidateBarHeight, 85),
            number(SettingKeys.AndroidKeyLetterSize, 90),
            number(SettingKeys.AndroidKeyLabelSize, 100),
            number(SettingKeys.AndroidKeySize, 100)
        )
    ),
    METASEQUOIA(
        R.string.keyboard_style_metasequoia,
        listOf(
            choice(SettingKeys.AndroidSymbolNumberKeys, "combined"),
            flag(SettingKeys.AndroidKeyCornerHints, true),
            choice(SettingKeys.AndroidLetterKeyCase, "lower"),
            choice(SettingKeys.AndroidNineKeyLetterCase, "upper"),
            flag(SettingKeys.AndroidSpaceLabel, true),
            choice(SettingKeys.AndroidVoiceKey, "space"),
            choice(SettingKeys.AndroidToolbarLayout, "fixed"),
            tools(SettingKeys.AndroidToolbarItems.DEFAULT),
            number(SettingKeys.AndroidCandidateBarHeight, 100),
            number(SettingKeys.AndroidKeyLetterSize, 100),
            number(SettingKeys.AndroidKeyLabelSize, 100),
            number(SettingKeys.AndroidKeySize, 100)
        )
    );

    val values: Map<String, Any> get() = items.associate { it.storage to it.value }

    fun matches(store: SettingsStore): Boolean = items.all { it.effective(store) == it.value }
}

class StyleUndo internal constructor(private val restore: () -> Unit) {
    fun undo() = restore()
}

private class Applied(val before: Map<String, Any?>, val written: Map<String, Any>)

class KeyboardStyles(private val store: SettingsStore) {
    private var applied: Applied? = null

    fun current(): KeyboardStyle? = KeyboardStyle.entries.firstOrNull { it.matches(store) }

    fun apply(style: KeyboardStyle): StyleUndo? {
        if (current() == style) return null
        val stored = store.raw().all
        val before = untouched()?.before ?: style.values.mapValues { stored[it.key] }
        applied = Applied(before, style.values)
        store.writeStyleValues(style.values)
        return StyleUndo(::restore)
    }

    fun forget() {
        applied = null
    }

    fun watch(ended: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (applied != null && untouched() == null) {
                forget()
                ended()
            }
        }
        store.raw().registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { store.raw().unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun untouched(): Applied? {
        val last = applied ?: return null
        val stored = store.raw().all
        return last.takeIf { last.written.all { stored[it.key] == it.value } }
    }

    private fun restore() {
        val last = untouched() ?: return
        forget()
        store.writeStyleValues(last.before)
    }
}
