/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import app.msime.android.core.MsimeEngine
import app.msime.android.engine.activeMode
import app.msime.android.engine.fullPinyin
import app.msime.android.engine.spellsPinyin
import app.msime.android.engine.zhuyinActive
import app.msime.android.keyboard.KeySpelling

fun keySpelling(engine: MsimeEngine, mode: Int): KeySpelling {
    if (!engine.composing()) return KeySpelling()
    val chinese = mode == MsimeEngine.MODE_CHINESE
    val special = engine.activeMode() != null || engine.zhuyinActive()
    return KeySpelling(
        composing = true,
        chinese = chinese,
        separates = chinese && !special && engine.scheme.fullPinyin,
        confirms = special || mode == MsimeEngine.MODE_JAPANESE || (chinese && engine.scheme.spellsPinyin),
        quickMode = engine.activeMode() != null
    )
}
