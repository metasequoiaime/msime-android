/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import kotlin.math.abs

class MicPress(
    private val holdMillis: Int,
    private val travel: Float,
    private val schedule: (Int, () -> Unit) -> () -> Unit,
    private val listener: Listener
) {
    interface Listener {
        fun tapped()

        fun holdStarted()

        fun dragged(raised: Float, across: Float)

        fun released(zone: MicZone)
    }

    private var startX = 0f
    private var startY = 0f
    private var pending: (() -> Unit)? = null
    private var holding = false
    private var pressed = false

    fun down(x: Float, y: Float) {
        cancel()
        startX = x
        startY = y
        pressed = true
        pending = schedule(holdMillis) {
            pending = null
            holding = true
            listener.holdStarted()
        }
    }

    fun move(x: Float, y: Float) {
        if (holding) {
            listener.dragged(startY - y, x - startX)
        } else if (abs(x - startX) >= travel || abs(y - startY) >= travel) {
            forget()
        }
    }

    fun up() {
        if (!pressed) return
        val held = holding
        forget()
        if (held) listener.released(MicZone.NONE) else listener.tapped()
    }

    fun cancel() {
        val held = holding
        forget()
        if (held) listener.released(MicZone.CANCEL)
    }

    private fun forget() {
        pending?.invoke()
        pending = null
        pressed = false
        holding = false
    }
}
