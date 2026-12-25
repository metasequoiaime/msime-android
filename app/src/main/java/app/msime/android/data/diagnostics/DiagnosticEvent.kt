/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.diagnostics

enum class DiagnosticModule { IME, ENGINE, NET }

enum class DiagnosticEvent(val module: DiagnosticModule, val followsInput: Boolean) {
    SERVICE_STARTED(DiagnosticModule.IME, false),
    SERVICE_STOPPED(DiagnosticModule.IME, false),
    DICTIONARY_LOADED(DiagnosticModule.ENGINE, false),
    DICTIONARY_FAILED(DiagnosticModule.ENGINE, false),
    INPUT_STARTED(DiagnosticModule.IME, true)
}
