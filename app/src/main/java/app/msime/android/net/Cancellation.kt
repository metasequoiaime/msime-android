/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class Cancellation {
    private val signal = CountDownLatch(1)
    private var abort: (() -> Unit)? = null

    val cancelled: Boolean get() = signal.count == 0L

    fun cancel() {
        val action = synchronized(this) {
            signal.countDown()
            abort
        }
        action?.invoke()
    }

    internal fun onCancel(action: () -> Unit) {
        val late = synchronized(this) {
            abort = action
            cancelled
        }
        if (late) action()
    }

    internal fun pause(millis: Long): Boolean = !signal.await(millis, TimeUnit.MILLISECONDS)
}
