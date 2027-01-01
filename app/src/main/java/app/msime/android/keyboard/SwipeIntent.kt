/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.keyboard

import kotlin.math.abs

internal const val SWIPE_SLOP_DP = 16f
internal const val LETTER_REACH_DP = 28f
private const val DELETE_LEFT_REACH_DP = 40f
internal const val STEEPNESS = 2f

internal fun swipeIntent(action: KeyAction, dxDp: Float, dyDp: Float): Int? {
    val across = abs(dxDp)
    val along = abs(dyDp)
    val vertical = if (dyDp > 0) KeyboardLayouts.ACTION_SWIPE_DOWN else KeyboardLayouts.ACTION_SWIPE_UP
    return when (action) {
        is KeyAction.Letter, KeyAction.Shift ->
            vertical.takeIf { along >= LETTER_REACH_DP && along >= across * STEEPNESS }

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
