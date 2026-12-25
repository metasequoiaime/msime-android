/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore

fun carryOverLegacyCounts(settings: SettingsStore, store: StatisticsStore) {
    val chars = settings.statChars().toLong()
    val keyPresses = settings.statKeys().toLong()
    val counted = chars > 0 || keyPresses > 0
    if (!counted && settings.statMillis() <= 0) return
    if (!settings.raw().contains(SettingKeys.StatisticsEnabled.STORAGE)) {
        settings.setBool(SettingKeys.StatisticsEnabled.STORAGE, true)
    }
    if (counted && !store.carryOver(chars, keyPresses)) return
    settings.clearStats()
}
