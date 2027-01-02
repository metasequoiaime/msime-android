/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.View
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.engine.typesPinyinLetters
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.SwipeTable
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import app.msime.android.settings.read

fun SettingsStore.showsChinesePunctuation(): Boolean = ToolbarSettings(this).chinesePunctuation()

private const val FACED_MARKS = ",.?![]/~;:()$\"\\"

private val ENGLISH_SYMBOLS = mapOf("c" to "/")

class ChromeSwipeSymbols(
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine,
    private val host: KeyboardChrome.Host
) {
    private var keyboard: KeyboardView? = null
    private var swipeApplies = false
    private var mode = MsimeEngine.MODE_ENGLISH
    private var literalField = false

    fun attach(root: View) {
        keyboard = root.findViewById(R.id.keyboard_view)
    }

    fun applyFor(keyboardType: Int, mode: Int, literalField: Boolean = false) {
        this.literalField = literalField
        val pinyin = settings.chosenScheme()?.engine?.typesPinyinLetters == true
        this.mode = mode
        apply(keyboardType == SettingsStore.KEYBOARD_26 && mode == MsimeEngine.MODE_CHINESE && pinyin)
    }

    fun refresh() = apply(swipeApplies)

    private fun apply(pinyinLetters: Boolean) {
        swipeApplies = pinyinLetters
        val lockedToChinese = settings.locksEnglishKeysToChineseMarks(mode)
        val table = when {
            pinyinLetters -> ToolbarSettings(settings).pinyinSwipeSymbols()
            mode == MsimeEngine.MODE_ENGLISH && !lockedToChinese -> ENGLISH_SYMBOLS
            else -> emptyMap()
        }
        val chineseKeys = mode == MsimeEngine.MODE_CHINESE
        keyboard?.setSwipeSymbols(
            SwipeTable(table),
            (chineseKeys && settings.showsChinesePunctuation()) || lockedToChinese,
            mode != MsimeEngine.MODE_ENGLISH && !literalField && settings.read(SettingKeys.AndroidFullWidth)
        )
        showMarks()
    }

    private fun showMarks() {
        val faces = if (host.ready()) {
            FACED_MARKS.associateWith { key -> typedMark(literalField, key) { engine().punctuation(it) } }
        } else {
            emptyMap()
        }
        keyboard?.setMarkFaces(faces, literalField)
        host.marksChanged()
    }
}
