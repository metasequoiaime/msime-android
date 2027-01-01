/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.os.Process
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.data.BundledDictionaries
import app.msime.android.engine.NextWordsFinder
import app.msime.android.engine.NextWordsJob
import app.msime.android.engine.finishNextWords
import app.msime.android.engine.prepareNextWords
import app.msime.android.keyboard.CandidateView
import app.msime.android.keyboard.TopStripFrame
import app.msime.android.privacy.PrivacyGate
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.read
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class NextWords(
    private val engine: () -> MsimeEngine,
    private val editor: EditorGateway,
    private val privacy: PrivacyGate,
    private val wanted: () -> Boolean,
    private val finder: () -> NextWordsFinder,
    private val background: Executor,
    private val main: Executor,
    private val commit: (String) -> Unit
) : KeyboardFeature {
    private class Asked(val before: String, val job: NextWordsJob)

    private var strip: TopStripFrame? = null
    private var row: CandidateView? = null
    private var opened: NextWordsFinder? = null
    private var warming = false
    private var ready = false
    private var restsAt: Int? = null
    private var written: String? = null
    private var asked: Asked? = null
    private var shownAfter: String? = null
    private var words = emptyList<String>()

    override fun attached(root: View) {
        strip = root.findViewById(R.id.top_strip)
        row = root.findViewById<CandidateView>(R.id.next_words).also {
            it.suggesting = true
            it.setListener(Taps())
        }
        render()
    }

    override fun toolbarBuilt(toolbar: ViewGroup) {
        row?.refreshColors()
    }

    override fun chosen(text: String) {
        written = text
    }

    override fun viewUpdated() {
        if (engine().composing()) {
            withdraw()
            warm()
        } else {
            val text = written
            written = null
            if (text != null) ask(text) else keepOnlyInPlace()
        }
        written = null
        render()
    }

    override fun selectionChanged(start: Int, end: Int, composingStart: Int, composingEnd: Int) {
        if (place?.isEmpty() == true && composingStart < 0) {
            val home = restsAt ?: start.also { restsAt = it }
            if (start != home || end != home) withdraw()
        }
        keepOnlyInPlace()
    }

    override fun inputStarted(info: EditorInfo?, restarting: Boolean) =
        if (restarting) keepOnlyInPlace() else withdraw()

    override fun inputViewFinished() = withdraw()

    override fun softKey() = withdraw()

    override fun key(event: KeyEvent): Boolean {
        withdraw()
        return false
    }

    override fun destroyed() {
        withdraw()
        val finder = opened
        opened = null
        background.execute { finder?.close() }
        (background as? ExecutorService)?.shutdown()
    }

    private val place: String? get() = asked?.before ?: shownAfter

    private fun before(): String = committedContext(editor, privacy)

    private fun keepOnlyInPlace() {
        val place = place ?: return
        if (before() != place) withdraw()
    }

    private fun warm() {
        if (warming || !wanted()) return
        val job = engine().prepareNextWords("") ?: return
        warming = true
        find(job) {
            job.close()
            ready = true
        }
    }

    private fun ask(text: String) {
        withdraw()
        if (!wanted() || !privacy.showsContent || editor.policy == TextPolicy.LITERAL) return
        val place = before()
        val context = place.ifEmpty { text }
        if (!endsInHan(context)) return
        val job = engine().prepareNextWords(context) ?: return
        restsAt = null
        val request = Asked(place, job)
        asked = request
        find(job) { deliver(request) }
    }

    private fun find(job: NextWordsJob, found: () -> Unit) {
        val finder = opened ?: finder().also { opened = it }
        background.execute {
            finder.run(job)
            main.execute(found)
        }
    }

    private fun deliver(request: Asked) {
        if (asked === request) {
            asked = null
            words = engine().finishNextWords(request.job)
            shownAfter = request.before.takeIf { words.isNotEmpty() }
            render()
        }
        request.job.close()
    }

    private fun withdraw() {
        if (asked == null && words.isEmpty()) return
        asked = null
        shownAfter = null
        words = emptyList()
        render()
    }

    private fun render() {
        val strip = strip ?: return
        val row = row ?: return
        if (strip.coveredByAnother(row)) {
            words = emptyList()
            shownAfter = null
            asked = null
        }
        row.setCandidates("", words.map { MsimeEngine.Candidate(it, "", "", 0) })
        strip.cover(row, !strip.composing && (words.isNotEmpty() || (ready && asked != null)))
    }

    private inner class Taps : CandidateView.Listener {
        override fun onCandidateSelected(indexInAll: Int) {
            val word = words.getOrNull(indexInAll) ?: return
            commit(word)
            ask(word)
            render()
        }

        override fun onCandidateLongPress(indexInAll: Int, text: String, rawX: Float, rawY: Float) = Unit

        override fun onExpand() = withdraw()
    }
}

private fun endsInHan(text: String): Boolean =
    text.isNotEmpty() && Character.UnicodeScript.of(text.codePointBefore(text.length)) == Character.UnicodeScript.HAN

fun nextWords(
    context: Context,
    engine: () -> MsimeEngine,
    editor: EditorGateway,
    privacy: PrivacyGate,
    settings: SettingsStore,
    mode: () -> Int,
    commit: (String) -> Unit
) = NextWords(
    engine,
    editor,
    privacy,
    { mode() == MsimeEngine.MODE_CHINESE && settings.read(SettingKeys.AndroidNextWords) },
    { NextWordsFinder.over(BundledDictionaries.pinyin(context)) },
    Executors.newSingleThreadExecutor { task ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            task.run()
        }, "msime-next-words").apply { isDaemon = true }
    },
    context.mainExecutor,
    commit
)
