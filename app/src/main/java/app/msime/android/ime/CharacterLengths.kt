/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.icu.text.BreakIterator

fun firstCharacterLength(text: String): Int {
    val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
    return if (text.isEmpty()) 0 else characters.following(0)
}

fun characterLengthsFromEnd(text: String): List<Int> {
    val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
    val lengths = ArrayList<Int>()
    var end = text.length
    while (end > 0) {
        val start = characters.preceding(end)
        lengths.add(end - start)
        end = start
    }
    return lengths
}
