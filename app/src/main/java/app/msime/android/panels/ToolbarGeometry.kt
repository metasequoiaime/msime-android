/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import kotlin.math.abs

private const val EDGE_CENTER_DP = 23f
private const val SLOT_DP = 58f

class ToolbarGeometry(
    private val width: Float,
    private val count: Int,
    density: Float,
    private val trailing: Int = 0,
    private val spread: Boolean = false
) {
    private val scale = minOf(1f, width / (411f * density)) * density
    private val aligned = trailing == 2 && count == REFERENCE.size
    private val edge = EDGE_CENTER_DP * density
    private val widest = if (spread) width else SLOT_DP * density
    private val step = if (count > 1) minOf(widest, (width - 2 * edge) / (count - 1)) else 2 * edge
    private val leading = count - trailing

    fun center(slot: Int): Float = when {
        aligned && slot < leading -> REFERENCE[slot] * scale
        aligned -> width - (411f - REFERENCE[slot]) * scale
        slot < leading -> edge + slot * step
        else -> width - edge - (count - 1 - slot) * step
    }

    fun separator(): Float = if (aligned) {
        (width - 411f * scale) / 2f + 289.9f * scale
    } else {
        (center(leading - 1) + center(leading)) / 2f
    }

    fun left(slot: Int): Float = when {
        slot == 0 -> 0f
        aligned && slot == leading -> maxOf(separator(), center(slot) - 34f * scale)
        aligned -> (center(slot - 1) + center(slot)) / 2f
        else -> center(slot) - step / 2f
    }

    fun right(slot: Int): Float = when {
        count == 1 -> 2 * edge
        (spread || trailing > 0) && slot == count - 1 -> width
        aligned && slot == leading - 1 -> minOf(separator(), center(slot) + 37f * scale)
        aligned -> left(slot + 1)
        else -> center(slot) + step / 2f
    }

    private companion object {
        val REFERENCE = floatArrayOf(32.3f, 87.9f, 143.1f, 197.7f, 253.5f, 322.2f, 378.4f)
    }

    fun dropSlot(x: Float): Int {
        val first = if (spread) 0 else 1
        return (first until leading).minByOrNull { abs(center(it) - x) } ?: 0
    }
}
