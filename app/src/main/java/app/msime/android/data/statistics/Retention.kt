/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

import app.msime.android.settings.SettingKeys
import java.time.LocalDate

enum class Retention(val stored: String, private val days: Long?) {
    FOREVER("forever", null),
    DAYS_30("30d", 30),
    DAYS_90("90d", 90),
    DAYS_180("180d", 180),
    DAYS_365("365d", 365);

    fun firstKept(today: LocalDate): LocalDate? = days?.let { today.minusDays(it - 1) }

    companion object {
        fun of(stored: String?): Retention {
            val known = SettingKeys.StatisticsRetention.read(stored)
            return entries.first { it.stored == known }
        }
    }
}
