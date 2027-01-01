/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

private const val INTO_ITS_NOTCH = 0.6f

class EraseStops(count: Int) {
    private val at = List(count) { it + INTO_ITS_NOTCH }

    val farthest: Float get() = at.last()

    fun passed(notches: Float): Int = at.binarySearch { if (it <= notches) -1 else 1 }.inv()
}
