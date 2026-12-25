/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.data.statistics

private const val LONGEST_PAUSE_MILLIS = 10_000L

fun activeMillis(previousCommitAt: Long?, commitAt: Long): Long {
    if (previousCommitAt == null) return 0
    val pause = commitAt - previousCommitAt
    return if (pause in 0..LONGEST_PAUSE_MILLIS) pause else 0
}
