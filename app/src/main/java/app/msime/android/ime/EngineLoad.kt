/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.inputmethodservice.InputMethodService
import app.msime.android.core.MsimeEngine
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.privacy.PrivacyGate
import java.util.concurrent.atomic.AtomicBoolean

class EngineLoad(
    private val startup: EngineStartup,
    private val service: InputMethodService,
    private val records: ServiceRecords,
    private val privacy: PrivacyGate,
    private val finished: (first: Boolean) -> Any?
) {
    @Volatile
    var ready = false
        private set

    @Volatile
    var outcome = LoadOutcome(null)
        private set

    val problem: LoadProblem? get() = outcome.problem

    private val running = AtomicBoolean()
    private val letters = mutableListOf<KeyboardLayouts.Key>()
    private var typedInto: Any? = null
    private var unapplied: (() -> Unit)? = null

    val held: String get() = letters.mapNotNull { written(it.action) }.joinToString("")

    private fun written(action: KeyAction): String? = when (action) {
        is KeyAction.Letter -> action.char.toString()
        is KeyAction.Literal -> action.text
        is KeyAction.Direct -> action.char.toString()
        is KeyAction.Punctuation -> action.ascii.toString()
        else -> null
    }

    fun start(target: MsimeEngine) {
        if (!running.compareAndSet(false, true)) return
        records.loadDictionaries {
            try {
                val first = !ready
                outcome = startup.load(target)
                finished(first)
            } finally {
                running.set(false)
            }
        }
    }

    fun stopped() {
        ready = false
    }

    fun retry(target: MsimeEngine) {
        if (ready && problem?.worthRetrying == true) start(target)
    }

    fun show(
        first: Boolean,
        composing: Boolean,
        preferences: SettingsApplication,
        screen: KeyboardScreen,
        keys: KeyDispatch,
        tell: (LoadProblem) -> Unit,
        install: () -> Unit
    ) {
        ready = true
        if (first) install()
        unapplied = {
            if (first) preferences.apply() else preferences.reapply()
            screen.applyKeyboardLayout()
        }
        settle(composing && !first)
        release { keys.onKey(it, KeyboardLayouts.ACTION_TAP) }
        problem?.takeUnless { it.worthRetrying }?.let(tell)
        screen.update()
    }

    fun settle(composing: Boolean) {
        if (composing) return
        val apply = unapplied ?: return
        unapplied = null
        apply()
    }

    fun holds(key: KeyboardLayouts.Key, gesture: Int): Boolean {
        if (privacy.sensitive) {
            letters.clear()
            return key.action != KeyAction.Space
        }
        if (typedInto !== service.currentInputEditorInfo) letters.clear()
        typedInto = service.currentInputEditorInfo
        if (letters.isEmpty() && key.action.actsOnTheField()) return false
        if (key.action == KeyAction.Delete) {
            letters.removeLastOrNull()
        } else if (waits(key.action, gesture)) {
            if (letters.size < HELD_LIMIT) letters.add(key)
        }
        return true
    }

    private fun KeyAction.actsOnTheField(): Boolean = this == KeyAction.Space || this == KeyAction.Enter

    private fun waits(action: KeyAction, gesture: Int): Boolean = when {
        action is KeyAction.Letter -> true
        gesture != KeyboardLayouts.ACTION_TAP -> false
        else -> written(action) != null || action.actsOnTheField()
    }

    private fun release(type: (KeyboardLayouts.Key) -> Unit) {
        val waiting = if (typedInto === service.currentInputEditorInfo) letters.toList() else emptyList()
        letters.clear()
        typedInto = null
        waiting.filterNot { it.action == KeyAction.Enter && !service.currentInputStarted }.forEach(type)
    }

    private companion object {
        const val HELD_LIMIT = 64
    }
}
