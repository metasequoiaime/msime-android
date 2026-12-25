/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

import android.content.Context

class NetworkConsent(context: Context) {
    private val accepted = context.applicationContext.getSharedPreferences("msime_consent", Context.MODE_PRIVATE)

    fun needsNotice(feature: String, destination: String): Boolean = accepted.getString(feature, null) != destination

    fun accept(feature: String, destination: String) {
        accepted.edit().putString(feature, destination).apply()
    }
}
