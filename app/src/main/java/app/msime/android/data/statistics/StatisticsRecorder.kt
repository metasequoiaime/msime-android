/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

import android.content.Context
import app.msime.android.data.dataExecutor
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.time.ZonedDateTime
import java.util.concurrent.Executor

class StatisticsRecorder(
    private val store: StatisticsStore,
    private val settings: SettingsStore,
    private val allowed: () -> Boolean,
    private val background: Executor,
    private val clock: () -> ZonedDateTime
) {
    constructor(context: Context, settings: SettingsStore, allowed: () -> Boolean) :
        this(StatisticsStore(context), settings, allowed, dataExecutor, { ZonedDateTime.now() })

    private var lastCommitAt: Long? = null

    fun carryOverLegacy() = background.execute { carryOverLegacyCounts(settings, store) }

    fun committed(text: CharSequence) {
        if (text.isEmpty()) return
        record { now ->
            val at = now.toInstant().toEpochMilli()
            val active = activeMillis(lastCommitAt, at)
            lastCommitAt = at
            Increment(now.toLocalDate(), now.hour, CharCounts.of(text), activeMillis = active)
        }
    }

    fun letterKey() = record { Increment(it.toLocalDate(), it.hour, keys = 1) }

    fun selected(index: Int) = record {
        Increment(it.toLocalDate(), it.hour, firstChoices = if (index == 0) 1 else 0, selections = 1)
    }

    private fun record(event: (ZonedDateTime) -> Increment) {
        val enabled =
            settings.getBool(SettingKeys.StatisticsEnabled.STORAGE, SettingKeys.StatisticsEnabled.DEFAULT)
        if (!enabled || !allowed()) return
        val increment = event(clock())
        val retention = Retention.of(
            settings.getString(SettingKeys.StatisticsRetention.STORAGE, SettingKeys.StatisticsRetention.DEFAULT)
        )
        background.execute { store.add(increment, retention) }
    }
}
