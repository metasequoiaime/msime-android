/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.core.MsimeEngine
import app.msime.android.engine.beginPeel
import app.msime.android.engine.endPeel
import app.msime.android.engine.peel
import app.msime.android.keyboard.EraseStops

private const val WINDOW = 4096
private const val CHECKED = 64
private const val EMBEDDED_OBJECT = '\uFFFC'

abstract class SlideEraser(private val editor: EditorGateway) {
    private val target = editor.target
    private var lost = false

    val here: Boolean get() = target === editor.target

    var open = true
        private set

    abstract val stops: EraseStops

    fun eraseTo(count: Int): Boolean {
        if (lost) return false
        lost = !here || !mark(count)
        return !lost
    }

    fun finish(cancelled: Boolean): Boolean {
        val restored = cancelled && eraseTo(0)
        open = false
        end()
        return restored
    }

    protected abstract fun mark(count: Int): Boolean

    protected open fun end() = Unit
}

class SpellingEraser private constructor(
    editor: EditorGateway,
    private val engine: MsimeEngine,
    keys: Int,
    private val refresh: () -> Unit
) : SlideEraser(editor) {
    override val stops = EraseStops(keys)

    override fun mark(count: Int): Boolean {
        if (!engine.peel(count)) return false
        refresh()
        return true
    }

    override fun end() = engine.endPeel()

    companion object {
        fun over(editor: EditorGateway, engine: MsimeEngine, refresh: () -> Unit): SpellingEraser? =
            engine.beginPeel().takeIf { it > 0 }?.let { SpellingEraser(editor, engine, it, refresh) }
    }
}

class TextEraser private constructor(
    private val editor: EditorGateway,
    private val before: CharSequence,
    characters: List<Int>
) : SlideEraser(editor) {
    private val lengths = characters.runningFold(0, Int::plus)
    private var erased = 0

    override val stops = EraseStops(characters.size)

    override fun mark(count: Int): Boolean {
        val wanted = lengths[count.coerceIn(lengths.indices)]
        if (wanted == erased) return true
        if (!untouched() || !(if (wanted > erased) erase(wanted) else restore(wanted))) return false
        erased = wanted
        return true
    }

    private fun erase(wanted: Int): Boolean = editor.deleteText(wanted - erased)

    private fun restore(wanted: Int): Boolean =
        editor.putText(before.subSequence(before.length - erased, before.length - wanted))

    private fun untouched(): Boolean {
        val left = before.dropLast(erased).takeLast(CHECKED).toString()
        val found = editor.textBefore(CHECKED) ?: return false
        val same = if (before.length < WINDOW) found == left else found.endsWith(left)
        return same && editor.selected().isEmpty()
    }

    companion object {
        fun over(editor: EditorGateway): TextEraser? {
            if (editor.selected().isNotEmpty()) return null
            val before = editor.styledBefore(WINDOW)?.takeIf { it.isNotEmpty() } ?: return null
            val text = before.toString()
            val plain = text.substringAfterLast(EMBEDDED_OBJECT)
            val whole = plain.length < text.length || text.length < WINDOW
            val characters = characterLengthsFromEnd(plain).let { if (whole) it else it.dropLast(1) }
            return if (characters.isEmpty()) null else TextEraser(editor, before, characters)
        }
    }
}
