/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import java.io.IOException
import java.util.concurrent.TimeUnit

internal class StalledTransfer : IOException("stalled")

internal class StallMeter(private val rule: Stall?) {
    private var windowStart = System.nanoTime()
    private var bytes = 0L

    fun add(count: Int) {
        val limit = rule ?: return
        bytes += count
        val now = System.nanoTime()
        if (TimeUnit.NANOSECONDS.toMillis(now - windowStart) < limit.windowMillis) return
        if (bytes < limit.minimumBytes) throw StalledTransfer()
        windowStart = now
        bytes = 0
    }
}
