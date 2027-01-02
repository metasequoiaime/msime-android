/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

private const val REMEMBERED = 32

internal class PreeditCursor {
    private val awaited = ArrayDeque<Pair<Int, Int>>()

    var after = 0
        private set

    fun atEnd(length: Int) = inside(length, length)

    fun inside(length: Int, caret: Int) {
        after = length - caret
        val place = length to caret
        if (awaited.lastOrNull() == place) return
        awaited.addLast(place)
        if (awaited.size > REMEMBERED) awaited.removeFirst()
    }

    fun placed(selection: IntRange, composing: IntRange): Boolean {
        if (selection.first != selection.last) return false
        val reported = (composing.last - composing.first) to (selection.first - composing.first)
        val at = awaited.indexOf(reported)
        repeat(at) { awaited.removeFirst() }
        return at >= 0
    }
}
