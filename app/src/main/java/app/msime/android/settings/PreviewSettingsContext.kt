/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences

class PreviewSettingsContext(base: Context, private val pending: Map<String, Any>, private val dark: Boolean? = null) :
    ContextWrapper(base) {
    override fun getApplicationContext(): Context = this

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = Unsaved(
        super.getSharedPreferences(name, mode),
        if (name == SettingsStore.PREFS) pending else emptyMap(),
        dark.takeIf { name == SettingsStore.PREFS }
    )

    private class Unsaved(
        private val stored: SharedPreferences,
        private val pending: Map<String, Any>,
        private val dark: Boolean?
    ) : SharedPreferences by stored {
        override fun getAll(): Map<String, *> = stored.all + pending

        override fun contains(key: String): Boolean = key in pending || stored.contains(key)

        override fun getString(key: String, defValue: String?): String? =
            if (key == SettingKeys.AppearanceThemeMode.STORAGE && dark != null) {
                if (dark) "dark" else "light"
            } else {
                pending[key] as? String ?: stored.getString(key, defValue)
            }

        override fun getInt(key: String, defValue: Int): Int = pending[key] as? Int ?: stored.getInt(key, defValue)

        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            pending[key] as? Boolean ?: stored.getBoolean(key, defValue)

        override fun edit(): SharedPreferences.Editor = Discarded
    }

    private object Discarded : SharedPreferences.Editor {
        override fun putString(key: String?, value: String?) = this

        override fun putStringSet(key: String?, values: MutableSet<String>?) = this

        override fun putInt(key: String?, value: Int) = this

        override fun putLong(key: String?, value: Long) = this

        override fun putFloat(key: String?, value: Float) = this

        override fun putBoolean(key: String?, value: Boolean) = this

        override fun remove(key: String?) = this

        override fun clear() = this

        override fun commit() = true

        override fun apply() = Unit
    }
}
