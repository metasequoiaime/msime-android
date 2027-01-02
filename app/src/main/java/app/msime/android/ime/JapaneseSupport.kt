/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.view.View
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.data.dataExecutor
import app.msime.android.engine.candidateCaret
import app.msime.android.engine.candidatePreedit
import app.msime.android.engine.loadJapaneseDictionary
import app.msime.android.engine.moveCaret
import app.msime.android.keyboard.PreeditChip
import app.msime.android.resources.JAPANESE_DICTIONARY
import app.msime.android.resources.JAPANESE_DICTIONARY_FILE
import app.msime.android.resources.OptionalResources
import app.msime.android.resources.optionalResources
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore

fun seekCaret(target: Int, caret: () -> Int, move: (Int) -> Boolean) {
    val step = if (target > caret()) 1 else -1
    while (caret() != target) {
        val before = caret()
        if (!move(step)) return
        val after = caret()
        if ((after - target) * step >= 0) {
            if ((after - target) * step > (target - before) * step) move(-step)
            return
        }
    }
}

class JapaneseSupport(
    private val context: Context,
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine?,
    private val mode: () -> Int,
    private val notify: (String) -> Unit,
    private val refresh: () -> Unit,
    private val placeLetterCaret: (Int) -> Unit = {},
    private val resources: () -> OptionalResources = { optionalResources(context) }
) : KeyboardFeature {
    private var watch: AutoCloseable? = null
    private var chip: PreeditChip? = null

    fun load(target: MsimeEngine) {
        val store = resources()
        read(store, target)
        watch?.close()
        watch = store.observe(JAPANESE_DICTIONARY) {
            dataExecutor.execute {
                if (engine() === target) read(store, target)
            }
        }
    }

    override fun attached(root: View) {
        chip = root.findViewById<PreeditChip>(R.id.preedit_chip)?.also { it.onTap = ::placeCaret }
    }

    override fun viewUpdated() {
        if (mode() != MsimeEngine.MODE_JAPANESE) return
        if (settings.getBool(HINTED.STORAGE, HINTED.DEFAULT)) return
        if (resources().ready(JAPANESE_DICTIONARY) != null) return
        settings.setBool(HINTED.STORAGE, true)
        notify(context.getString(R.string.japanese_dictionary_missing))
    }

    override fun destroyed() {
        watch?.close()
        watch = null
    }

    fun showReading(label: String?, swapped: List<Int> = emptyList(), caret: LabelCaret? = null) {
        val target = chip ?: return
        val current = engine()
        if (mode() == MsimeEngine.MODE_JAPANESE && current != null) {
            target.setText(current.candidatePreedit(), current.candidateCaret())
        } else if (label != null) {
            target.setText(label, caret?.drawn, swapped = swapped, placeable = caret != null)
        }
    }

    private fun placeCaret(index: Int) {
        if (mode() != MsimeEngine.MODE_JAPANESE) return placeLetterCaret(index)
        val current = engine() ?: return
        seekCaret(index, current::candidateCaret, current::moveCaret)
        refresh()
    }

    private fun read(store: OptionalResources, target: MsimeEngine) {
        val file = store.ready(JAPANESE_DICTIONARY)?.file(JAPANESE_DICTIONARY_FILE)
        target.loadJapaneseDictionary(file?.absolutePath.orEmpty())
    }

    private companion object {
        val HINTED = SettingKeys.InputJapaneseDictionaryHinted
    }
}
