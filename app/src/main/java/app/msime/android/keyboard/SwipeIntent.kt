/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import kotlin.math.abs

internal const val SWIPE_SLOP_DP = 16f
private const val DELETE_LEFT_REACH_DP = 40f
private const val STEEPNESS = 2f

internal class SymbolReach(val travelDp: Float, val steepness: Float, val backDp: Float) {
    fun reached(across: Float, along: Float): Boolean = along >= travelDp && along >= across * steepness
}

internal val LETTER_REACH = SymbolReach(travelDp = 28f, steepness = STEEPNESS, backDp = 20f)
private val SHIFT_REACH = SymbolReach(travelDp = 18f, steepness = 1f, backDp = 13f)

internal fun symbolReach(action: KeyAction): SymbolReach = if (action == KeyAction.Shift) SHIFT_REACH else LETTER_REACH

internal fun swipeIntent(action: KeyAction, dxDp: Float, dyDp: Float, reach: SymbolReach = LETTER_REACH): Int? {
    val across = abs(dxDp)
    val along = abs(dyDp)
    val vertical = if (dyDp > 0) KeyboardLayouts.ACTION_SWIPE_DOWN else KeyboardLayouts.ACTION_SWIPE_UP
    return when (action) {
        is KeyAction.Letter, KeyAction.Shift ->
            vertical.takeIf { reach.reached(across, along) }

        KeyAction.Delete -> when {
            dyDp < -SWIPE_SLOP_DP && along >= across -> vertical
            dxDp <= -DELETE_LEFT_REACH_DP && across >= along * STEEPNESS -> KeyboardLayouts.ACTION_SWIPE_LEFT
            else -> null
        }

        else -> when {
            maxOf(across, along) <= SWIPE_SLOP_DP -> null
            across <= along -> vertical
            dxDp > 0 -> KeyboardLayouts.ACTION_SWIPE_RIGHT
            else -> KeyboardLayouts.ACTION_SWIPE_LEFT
        }
    }
}
