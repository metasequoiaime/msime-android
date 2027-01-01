/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import app.msime.android.core.MsimeEngine

interface KeyboardFeature {
    fun attached(root: View) {}

    fun toolbarBuilt(toolbar: ViewGroup) {}

    fun inputStarted(info: EditorInfo?, restarting: Boolean) {}

    fun inputViewStarted() {}

    fun inputViewFinished() {}

    fun selectionChanged(start: Int, end: Int, composingStart: Int, composingEnd: Int) {}

    fun viewUpdated() {}

    fun wrote(text: String) {}

    fun chosen(text: String) {}

    fun key(event: KeyEvent): Boolean = false

    fun keyUp(event: KeyEvent): Boolean = false

    fun softKey() {}

    val talking: Boolean get() = false

    val hearingSpace: Boolean get() = false

    val spaceHoldFelt: Boolean get() = false

    fun holdSpace() {}

    fun talk() {}

    fun releaseSpace(cancelled: Boolean): Boolean = false

    fun listed(candidates: List<MsimeEngine.Candidate>): List<MsimeEngine.Candidate> = candidates

    fun picked(index: Int): Boolean = false

    fun trimMemory() {}

    fun destroyed() {}
}

class KeyboardFeatures {
    private val features = ArrayList<KeyboardFeature>()

    fun add(feature: KeyboardFeature) {
        features.add(feature)
    }

    fun add(first: KeyboardFeature, second: KeyboardFeature) {
        add(first)
        add(second)
    }

    fun attached(root: View) = features.forEach { it.attached(root) }

    fun toolbarBuilt(toolbar: ViewGroup) = features.forEach { it.toolbarBuilt(toolbar) }

    fun inputStarted(info: EditorInfo?, restarting: Boolean) = features.forEach { it.inputStarted(info, restarting) }

    fun inputViewStarted() = features.forEach { it.inputViewStarted() }

    fun inputViewFinished() = features.forEach { it.inputViewFinished() }

    fun selectionChanged(start: Int, end: Int, composingStart: Int, composingEnd: Int) =
        features.forEach { it.selectionChanged(start, end, composingStart, composingEnd) }

    fun viewUpdated() = features.forEach { it.viewUpdated() }

    fun wrote(text: String) = features.forEach { it.wrote(text) }

    fun chosen(text: String) = features.forEach { it.chosen(text) }

    fun key(event: KeyEvent): Boolean = features.any { it.key(event) }

    fun keyUp(event: KeyEvent): Boolean = features.any { it.keyUp(event) }

    fun softKey() = features.forEach { it.softKey() }

    val talking: Boolean get() = features.any { it.talking }

    val hearingSpace: Boolean get() = features.any { it.hearingSpace }

    val spaceHoldFelt: Boolean get() = features.any { it.spaceHoldFelt }

    fun holdSpace() = features.forEach { it.holdSpace() }

    fun talk() = features.forEach { it.talk() }

    fun releaseSpace(cancelled: Boolean): Boolean = features.map { it.releaseSpace(cancelled) }.any { it }

    fun listed(candidates: List<MsimeEngine.Candidate>): List<MsimeEngine.Candidate> =
        features.fold(candidates) { list, feature -> feature.listed(list) }

    fun picked(index: Int): Boolean = features.any { it.picked(index) }

    fun trimMemory() = features.forEach { it.trimMemory() }

    private val closers = ArrayList<() -> Unit>()

    fun closing(close: () -> Unit) {
        closers.add(close)
    }

    fun destroyed() {
        features.forEach { it.destroyed() }
        closers.forEach { it() }
    }
}
