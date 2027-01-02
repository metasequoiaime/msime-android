/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

class ShiftState(
    private val keeps: () -> Boolean,
    private val wantsCapital: () -> Boolean,
    private val now: () -> Long
) {
    private enum class Pressed { OFF, ONCE, LOCKED }

    private var pressed: Pressed? = null
    private var automatic = false
    private var firstTapAt: Long? = null

    val active: Boolean get() = pressed?.let { it != Pressed.OFF } ?: automatic

    val locked: Boolean get() = pressed == Pressed.LOCKED

    fun toggle() {
        val at = now()
        val doubled = firstTapAt?.let { at - it <= DOUBLE_TAP_MILLIS } == true
        firstTapAt = at.takeUnless { doubled || locked || keeps() }
        pressed = when {
            doubled -> Pressed.LOCKED
            active -> Pressed.OFF.takeIf { automatic }
            keeps() -> Pressed.LOCKED
            else -> Pressed.ONCE
        }
    }

    fun partTaps() {
        firstTapAt = null
    }

    fun take(): Boolean {
        val capital = active
        partTaps()
        if (!locked) release()
        return capital
    }

    fun release() {
        pressed = null
        automatic = false
        partTaps()
    }

    fun follow() {
        automatic = wantsCapital()
    }

    fun startOver() {
        partTaps()
        if (pressed == Pressed.OFF || !keeps()) pressed = null
    }

    companion object {
        const val DOUBLE_TAP_MILLIS = 400L
    }
}
