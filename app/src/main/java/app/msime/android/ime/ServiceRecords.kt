/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.os.SystemClock
import app.msime.android.data.diagnostics.DiagnosticEvent
import app.msime.android.data.diagnostics.DiagnosticLog
import app.msime.android.data.diagnostics.diagnosticLog
import app.msime.android.data.statistics.StatisticsRecorder
import app.msime.android.settings.SettingsStore

class ServiceRecords(private val statistics: StatisticsRecorder, private val diagnostics: DiagnosticLog) {
    constructor(context: Context, settings: SettingsStore, privacy: PrivacyGate) : this(
        StatisticsRecorder(context, settings) { !privacy.sensitive },
        diagnosticLog(context) { privacy.sensitive }
    )

    fun started() {
        statistics.carryOverLegacy()
        diagnostics.record(DiagnosticEvent.SERVICE_STARTED)
    }

    fun stopped() = diagnostics.record(DiagnosticEvent.SERVICE_STOPPED)

    fun inputStarted(scheme: Int) = diagnostics.record(DiagnosticEvent.INPUT_STARTED, scheme = scheme)

    fun committed(text: String) = statistics.committed(text)

    fun letterKey() = statistics.letterKey()

    fun selected(index: Int) = statistics.selected(index)

    fun loadDictionaries(load: () -> Unit) = Thread(timed(load), "msime-init").start()

    private fun timed(load: () -> Unit) = Runnable {
        val from = SystemClock.elapsedRealtime()
        try {
            load()
        } catch (error: Throwable) {
            diagnostics.failure(DiagnosticEvent.DICTIONARY_FAILED, error)
            throw error
        }
        diagnostics.record(DiagnosticEvent.DICTIONARY_LOADED, durationMillis = SystemClock.elapsedRealtime() - from)
    }
}
