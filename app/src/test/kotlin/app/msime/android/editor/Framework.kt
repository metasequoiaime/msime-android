/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.editor

data class Framework(
    val name: String,
    val callLatency: Long,
    val keyLatency: Long?,
    val reportLatency: Long,
    val coalescesReports: Boolean,
    val restartsOnAppEdit: Boolean,
    val keysFollowTrackedShift: Boolean,
    val basis: String,
    val immediate: Boolean = false,
    val appliesBatchAtItsEnd: Boolean = false
) {
    companion object {
        val DIRECT = Framework(
            name = "direct",
            callLatency = 0,
            keyLatency = 0,
            reportLatency = 0,
            coalescesReports = false,
            restartsOnAppEdit = false,
            keysFollowTrackedShift = true,
            basis = "a real EditText that applies every call at once and reports nothing; a test states each " +
                "report itself",
            immediate = true
        )

        val SYSTEM = Framework(
            name = "system",
            callLatency = 0,
            keyLatency = null,
            reportLatency = 0,
            coalescesReports = false,
            restartsOnAppEdit = true,
            keysFollowTrackedShift = true,
            basis = "real EditText, BaseInputConnection and TextView; sendKeyEvent is posted again behind the " +
                "calls already queued; TextView.setText restarts input; arrow keys follow " +
                "ArrowKeyMovementMethod on one line of left to right text, computed here because the " +
                "text layout of the test runtime does not measure"
        )

        val WEB = Framework(
            name = "web",
            callLatency = 16,
            keyLatency = null,
            reportLatency = 48,
            coalescesReports = true,
            restartsOnAppEdit = false,
            keysFollowTrackedShift = false,
            basis = "Chromium ThreadedInputConnection posts calls to the UI thread and reports state from the " +
                "renderer; a script that assigns value only moves the selection (emulator, redteam-d1)"
        )

        val COMPOSE = Framework(
            name = "compose",
            callLatency = 0,
            keyLatency = null,
            reportLatency = 16,
            coalescesReports = true,
            restartsOnAppEdit = false,
            keysFollowTrackedShift = true,
            basis = "Compose RecordingInputConnection applies a batch at endBatchEdit and reports the state " +
                "after the next recomposition",
            appliesBatchAtItsEnd = true
        )

        val FLUTTER = Framework(
            name = "flutter",
            callLatency = 0,
            keyLatency = 32,
            reportLatency = 16,
            coalescesReports = false,
            restartsOnAppEdit = true,
            keysFollowTrackedShift = false,
            basis = "Flutter KeyboardManager sends key events to the framework and redispatches them " +
                "asynchronously; TextInputPlugin restarts input when the framework rewrites the value"
        )

        val REACT_NATIVE = Framework(
            name = "react-native",
            callLatency = 0,
            keyLatency = null,
            reportLatency = 0,
            coalescesReports = false,
            restartsOnAppEdit = false,
            keysFollowTrackedShift = true,
            basis = "ReactEditText is an EditText; JavaScript writes the value back later and " +
                "ReactEditText.canUpdateWithEventCount drops a write older than the last change"
        )

        val SLUGGISH = Framework(
            name = "sluggish",
            callLatency = 400,
            keyLatency = null,
            reportLatency = 400,
            coalescesReports = false,
            restartsOnAppEdit = true,
            keysFollowTrackedShift = true,
            basis = "a busy main thread delays every message of a system editor and keeps their order"
        )
    }
}
