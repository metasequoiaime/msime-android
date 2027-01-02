/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

data class KeySpelling(
    val composing: Boolean = false,
    val chinese: Boolean = false,
    val separates: Boolean = false,
    val confirms: Boolean = false,
    val quickMode: Boolean = false
)
