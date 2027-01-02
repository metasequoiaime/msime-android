/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.core.MsimeEngine
import app.msime.android.engine.activeMode
import app.msime.android.engine.caret
import app.msime.android.engine.gridCaret
import app.msime.android.engine.gridSpelling
import app.msime.android.engine.letterCaret
import app.msime.android.engine.moveLetterCaret
import app.msime.android.engine.pickedText
import app.msime.android.engine.preeditFull
import app.msime.android.engine.preeditSplit
import app.msime.android.engine.zhuyinActive
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.read
import kotlin.math.abs

private val TWO_LETTER_INITIALS = setOf("zh", "ch", "sh")
private val SYLLABLES = Regex("[^' ]+")

private fun Char?.parts() = this == SEPARATOR || this == ' '

private fun String.letters() = filterNot { it.parts() }

private fun walk(keys: String, caret: Int, shown: String): Int {
    var at = 0
    for (key in keys.take(caret)) {
        if (key.parts()) {
            if (shown.getOrNull(at).parts()) at++
            continue
        }
        while (shown.getOrNull(at).parts()) at++
        if (at < shown.length) at++
    }
    return at
}

private fun afterKeys(typed: String, spelled: String, keys: Int): Int = when {
    typed.equals(spelled, ignoreCase = true) -> keys
    spelled.take(2) in TWO_LETTER_INITIALS -> minOf(keys, 1) * 2
    else -> minOf(keys, 1)
}

private fun sameSyllable(split: String, at: Int, full: String): Int {
    val typed = SYLLABLES.findAll(split).toList()
    val spelled = SYLLABLES.findAll(full).toList()
    val index = typed.indexOfLast { it.range.first <= at }
    if (typed.size != spelled.size || index < 0) return at.coerceAtMost(full.length)
    val from = typed[index]
    val to = spelled[index]
    val keys = at - from.range.first
    val past = keys - from.value.length
    val offset = if (past >= 0) to.value.length + past else afterKeys(from.value, to.value, keys)
    return (to.range.first + offset).coerceAtMost(full.length)
}

fun caretInLabel(raw: String, caret: Int, split: String, full: String, label: String): Int = when {
    caret >= raw.length -> label.length

    raw.letters().equals(label.letters(), ignoreCase = true) -> walk(raw, caret, label)

    else -> {
        val inSplit = walk(raw, caret, split)
        if (split.letters().equals(label.letters(), ignoreCase = true)) {
            walk(split, inSplit, label)
        } else {
            walk(full, sameSyllable(split, inSplit, full), label)
        }
    }
}

class LabelCaret(val drawn: Int?)

class PreeditCaret(
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine?,
    private val refresh: () -> Unit
) {
    private var stops: List<Int> = emptyList()

    fun offsetIn(label: String?): LabelCaret? {
        stops = emptyList()
        val current = engine() ?: return null
        val caret = current.letterCaret() ?: return null
        if (label == null) return null
        val raw = current.raw()
        stops = (0..raw.length).map { current.letterOffset(raw, it, label) }
        val drawn = caret < raw.length || settings.read(SettingKeys.AndroidPreeditCaret)
        return LabelCaret(stops.getOrNull(caret).takeIf { drawn })
    }

    fun insideOf(inline: String, japanese: Boolean): Int? {
        val current = engine() ?: return null
        if (japanese) return current.caret().takeIf { inline == current.preedit() && it in inline.indices }
        val caret = current.letterCaret()
        if (caret != null) {
            val raw = current.raw()
            return if (caret < raw.length) current.letterOffset(raw, caret, inline) else null
        }
        if (!onGrid(current)) return null
        val spelling = current.gridSpelling()
        val at = current.gridCaret()
        if (at >= spelling.length) return null
        val lead = current.lead(inline)
        return lead + readingOffsetForCaret(inline.substring(lead), spelling, at)
    }

    val awayFromTheEnd: Boolean
        get() {
            val current = engine() ?: return false
            val caret = current.letterCaret() ?: return onGrid(current) &&
                current.gridCaret() < current.gridSpelling().length
            return caret < current.raw().length
        }

    private fun onGrid(current: MsimeEngine): Boolean = settings.keyboardType() in GRID_KEYBOARDS &&
        current.composing() && current.activeMode() == null && !current.zhuyinActive()

    private fun MsimeEngine.lead(shown: String): Int =
        pickedText().let { if (it.isEmpty()) 0 else it.length + 1 }.coerceAtMost(shown.length)

    private fun MsimeEngine.letterOffset(raw: String, caret: Int, shown: String): Int {
        val lead = lead(shown)
        return lead + caretInLabel(raw, caret, preeditSplit(), preeditFull(), shown.substring(lead))
    }

    fun place(offset: Int) {
        val current = engine() ?: return
        val caret = current.letterCaret() ?: return
        val target = stops.indices.minByOrNull { abs(stops[it] - offset) } ?: return
        if (current.moveLetterCaret(target - caret)) refresh()
    }
}
