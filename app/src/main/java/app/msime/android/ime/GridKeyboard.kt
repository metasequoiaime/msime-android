/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.View
import android.widget.Toast
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.engine.gridCaret
import app.msime.android.engine.gridChoices
import app.msime.android.engine.gridSpelling
import app.msime.android.engine.pickedText
import app.msime.android.keyboard.ColumnFrame
import app.msime.android.keyboard.KeyboardLayout
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.PreeditChip
import app.msime.android.keyboard.ReadingColumn
import app.msime.android.settings.NineKeyMarks

private val ENGLISH_MARKS = listOf(",", ".", "?", "!", ":", "'")
private val OPERATORS = listOf("%", "/", "-", "+", "*", "=", "(", ")", ":", ",", "~", "#", "￥", "^")

class GridColumn(
    val shown: Boolean,
    val items: List<String>,
    val picks: List<Int> = items.indices.toList(),
    val marks: Boolean = false
) {
    companion object {
        private val HIDDEN = GridColumn(false, emptyList())

        val OPERATOR_COLUMN = GridColumn(true, OPERATORS, marks = true)

        fun of(
            nine: Boolean,
            chinese: Boolean,
            composing: Boolean,
            helpcode: Boolean,
            chineseMarks: () -> List<String> = { NineKeyMarks.DEFAULT },
            choices: () -> List<String>
        ) = when {
            !chinese -> if (nine) marks(ENGLISH_MARKS) else HIDDEN
            nine -> if (composing) syllables(choices()) else marks(chineseMarks())
            composing && helpcode -> choices().let { GridColumn(it.isNotEmpty(), it) }
            else -> HIDDEN
        }

        private fun marks(marks: List<String>) = GridColumn(true, marks, marks = true)

        private fun syllables(choices: List<String>): GridColumn {
            val picks = choices.indices.filter { choices[it].all(Char::isLowerCase) }
            return GridColumn(true, picks.map(choices::get), picks)
        }
    }
}

class GridKeyboard(
    private val engine: () -> MsimeEngine,
    private val input: InputController,
    private val chineseMarks: () -> List<String>,
    private val caretAtEnd: () -> Boolean,
    private val chinese: () -> Boolean
) : KeyboardFeature {
    private class Views(root: View) {
        val frame: ColumnFrame = root.findViewById(R.id.keyboard_column)
        val column: ReadingColumn = root.findViewById(R.id.reading_column)
        val keyboard: KeyboardView = root.findViewById(R.id.keyboard_view)
        val chip: PreeditChip = root.findViewById(R.id.preedit_chip)
        var tapsHooked = false
    }

    private var views: Views? = null
    private var marks = true
    private var picks: List<Int> = emptyList()
    private var items: List<String> = emptyList()
    private var locked: List<String> = emptyList()

    override fun attached(root: View) {
        val attached = Views(root)
        views = attached
        attached.column.onPick = ::pick
        input.onKeyLimit = { Toast.makeText(root.context, R.string.grid_key_limit, Toast.LENGTH_SHORT).show() }
    }

    override fun viewUpdated() {
        val current = views ?: return
        hookTaps(current)
        val layout = current.keyboard.shownLayout
        val grid = isGrid(layout)
        val composing = grid && engine().composing()
        val content = if (layout.operatorColumn) {
            GridColumn.OPERATOR_COLUMN
        } else {
            GridColumn.of(
                nine = layout === KeyboardLayout.NINE_KEY,
                chinese = grid && chinese(),
                composing = composing,
                helpcode = composing && '|' in engine().preedit(),
                chineseMarks = chineseMarks,
                choices = { engine().gridChoices() }
            )
        }
        current.frame.showsColumn = content.shown
        marks = content.marks
        picks = content.picks
        items = content.items
        if (!composing) locked = emptyList()
        current.column.show(
            content.items.map {
                ReadingColumn.Item(
                    it,
                    it,
                    shrinks =
                        content.marks && it.codePointCount(0, it.length) > 1
                )
            }
        )
        if (composing) showCaret(current.chip)
    }

    private fun lock(syllable: String) {
        val reading = views?.chip?.getText()?.drop(readingStart()) ?: return
        val held = lockedReading(locked, reading).syllables
        val everySyllable = held.size == reading.split('\'', ' ').size
        locked = (if (everySyllable) held.dropLast(1) else held) + syllable
    }

    private fun pick(index: Int) {
        if (marks) {
            items.getOrNull(index)?.let(input::symbol)
            return
        }
        if (views?.keyboard?.shownLayout === KeyboardLayout.NINE_KEY) lock(items[index])
        input.chooseReading(picks[index])
    }

    private fun hookTaps(current: Views) {
        if (current.tapsHooked) return
        current.tapsHooked = true
        val otherwise = current.chip.onTap
        current.chip.onTap = { offset -> if (composingGrid()) tapReading(offset) else otherwise?.invoke(offset) }
    }

    private fun showCaret(chip: PreeditChip) {
        val shown = chip.getText()
        val start = readingStart()
        val reading = shown.drop(start)
        val held = lockedReading(locked, reading)
        locked = held.syllables
        val spelling = engine().gridSpelling()
        val caret = engine().gridCaret()
        val drawn = (start + readingOffsetForCaret(reading, spelling, caret))
            .takeIf { caret < spelling.length || caretAtEnd() }
        chip.setText(shown, drawn, if (held.end > 0) start + held.end else 0, placeable = true)
    }

    private fun tapReading(offset: Int) {
        val shown = views?.chip?.getText() ?: return
        val start = readingStart()
        input.moveCaret(caretForReadingTap(shown.drop(start), offset - start, engine().gridSpelling()))
    }

    private fun readingStart(): Int = engine().pickedText().let { if (it.isEmpty()) 0 else it.length + 1 }

    private fun composingGrid(): Boolean {
        val layout = views?.keyboard?.shownLayout ?: return false
        return isGrid(layout) && engine().composing()
    }

    private fun isGrid(layout: KeyboardLayout) = layout === KeyboardLayout.NINE_KEY ||
        layout === KeyboardLayout.FOURTEEN_KEY || layout === KeyboardLayout.EIGHTEEN_KEY
}
