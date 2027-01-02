/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.editor

import android.app.Activity
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.Selection
import android.text.method.MetaKeyKeyListener
import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.EditText
import android.widget.FrameLayout
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

interface InputClient {
    fun selectionChanged(oldStart: Int, oldEnd: Int, start: Int, end: Int, composingStart: Int, composingEnd: Int)

    fun restarted(info: EditorInfo)

    fun keyDown(code: Int, event: KeyEvent): Boolean

    fun keyUp(code: Int, event: KeyEvent): Boolean
}

private data class Mark(val start: Int, val end: Int, val composingStart: Int, val composingEnd: Int)

private data class Change(val old: Mark, val new: Mark)

class InlineSuggestion

abstract class EditorModel(val framework: Framework) {
    val timeline = Timeline()
    val journal = ArrayList<String>()
    val sent = ArrayList<String>()

    abstract val info: EditorInfo
    abstract val connection: InputConnection
    abstract val text: String
    open val offered: String get() = ""
    open val typedText: String get() = text
    open val beforeCursor: String get() = text
    open val keepsAsciiMarks: Boolean get() = false
    open val keepsLineBreaks: Boolean get() = true
    open val tellsTheKeyboard: Boolean get() = true

    abstract fun send()

    abstract fun clearByApp()

    protected val app = timeline.Lane(framework.callLatency)
    protected val keys = framework.keyLatency?.let { timeline.Lane(it) }
    protected val ime = timeline.Lane(framework.reportLatency)

    protected var client: InputClient? = null

    open fun attach(client: InputClient) {
        this.client = client
    }

    fun advance(millis: Long) = timeline.advance(millis)

    fun settle() = timeline.settle()

    fun hardware(code: Int, meta: Int = 0) {
        hardwareDown(code, meta)
        hardwareUp(code, meta)
    }

    fun shifted(code: Int) {
        val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        hardwareDown(KeyEvent.KEYCODE_SHIFT_LEFT, meta)
        hardwareDown(code, meta)
        settle()
        hardwareUp(code, meta)
        hardwareUp(KeyEvent.KEYCODE_SHIFT_LEFT, 0)
        settle()
    }

    private fun hardwareDown(code: Int, meta: Int) {
        val event = keyEvent(KeyEvent.ACTION_DOWN, code, meta)
        if (client?.keyDown(code, event) != true) receive(event)
    }

    private fun hardwareUp(code: Int, meta: Int) {
        val event = keyEvent(KeyEvent.ACTION_UP, code, meta)
        if (client?.keyUp(code, event) != true) receive(event)
    }

    private fun keyEvent(action: Int, code: Int, meta: Int): KeyEvent {
        val now = SystemClock.uptimeMillis()
        return KeyEvent(now, now, action, code, 0, meta)
    }

    abstract fun receive(event: KeyEvent)
}

open class TextEditorModel(
    framework: Framework,
    inputType: Int,
    imeOptions: Int = EditorInfo.IME_ACTION_DONE,
    maxLength: Int? = null
) : EditorModel(framework) {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    protected val view = EditText(activity)
    final override val info = EditorInfo()
    private val target: InputConnection
    private var latest: Mark
    private var merged: Change? = null
    private var batches = 0
    private val held = ArrayList<() -> Unit>()
    private var reactions = ArrayList<() -> Unit>()

    init {
        view.inputType = inputType
        view.imeOptions = imeOptions
        if (maxLength != null) view.filters = arrayOf(InputFilter.LengthFilter(maxLength))
        activity.setContentView(FrameLayout(activity).also { it.addView(view, WIDTH, HEIGHT) })
        view.requestFocus()
        idle()
        target = checkNotNull(view.onCreateInputConnection(info))
        view.setOnEditorActionListener { _, action, _ -> action != EditorInfo.IME_NULL && performed(action) }
        latest = mark()
    }

    var readable = true
    var asciiOnly = false
    override val keepsAsciiMarks: Boolean get() = asciiOnly
    final override val keepsLineBreaks: Boolean get() = view.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
    var holdsKeys = false
    var shiftHeld = false

    final override val connection: InputConnection = RemoteConnection(
        target,
        object : RemoteConnection.Wire {
            override val readable: Boolean get() = this@TextEditorModel.readable

            override fun write(call: String, apply: () -> Unit) {
                journal.add("call $call")
                queued { if (batches > 0 && framework.appliesBatchAtItsEnd) held.add(apply) else changing(apply) }
            }

            override fun read() = app.flush()

            override fun key(event: KeyEvent) {
                journal.add("call sendKeyEvent ${event.action} ${event.keyCode}")
                queued {
                    if (framework.immediate && !holdsKeys) receive(event) else (keys ?: app).post { receive(event) }
                }
            }

            override fun batch(opened: Boolean) {
                queued {
                    batches += if (opened) 1 else -1
                    if (batches > 0) return@queued
                    val due = held.toList()
                    held.clear()
                    due.forEach(::changing)
                    report()
                }
            }
        }
    )

    private fun queued(action: () -> Unit) {
        app.post(action)
        if (framework.immediate) app.flush()
    }

    final override val text: String get() = view.text.toString()

    final override val offered: String
        get() = suggested()
            ?.takeIf { view.selectionStart != view.selectionEnd }
            ?.let { text.substring(it.first, it.second) }
            .orEmpty()

    final override val typedText: String
        get() = suggested()?.let { text.removeRange(it.first, it.second) } ?: text

    final override val beforeCursor: String
        get() {
            val cursor = minOf(view.selectionStart, view.selectionEnd).coerceAtLeast(0)
            return text.substring(0, minOf(cursor, suggested()?.first ?: cursor))
        }

    private fun suggested(): Pair<Int, Int>? = view.text.getSpans(0, view.text.length, InlineSuggestion::class.java)
        .firstOrNull()
        ?.let { view.text.getSpanStart(it) to view.text.getSpanEnd(it) }

    val selectionStart: Int get() = view.selectionStart
    val selectionEnd: Int get() = view.selectionEnd
    val composingStart: Int get() = mark().composingStart
    val composingEnd: Int get() = mark().composingEnd
    val composing: String
        get() {
            val mark = mark()
            return if (mark.composingStart < 0) "" else text.substring(mark.composingStart, mark.composingEnd)
        }

    var sendsOnAction = false

    fun onChange(reaction: () -> Unit) {
        reactions.add(reaction)
    }

    fun later(millis: Long, action: () -> Unit) {
        val lane = timeline.Lane(millis)
        lane.post { changing(action) }
    }

    override fun receive(event: KeyEvent) {
        changing {
            if (!framework.keysFollowTrackedShift) MetaKeyKeyListener.resetMetaState(view.text)
            if (!movedCaret(event)) view.dispatchKeyEvent(event)
        }
    }

    private fun movedCaret(event: KeyEvent): Boolean {
        val step = when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> return false
        }
        if (event.action != KeyEvent.ACTION_DOWN) return true
        val text = view.text
        val from = Selection.getSelectionEnd(text)
        if (if (step < 0) from == 0 else from == text.length) return true
        val to = Character.offsetByCodePoints(text, from, step)
        val selecting = shiftHeld || event.isShiftPressed ||
            MetaKeyKeyListener.getMetaState(text, MetaKeyKeyListener.META_SHIFT_ON) == 1
        if (selecting) Selection.extendSelection(text, to) else Selection.setSelection(text, to)
        return true
    }

    override fun send() {
        sent.add(typedText)
        replace("")
    }

    override fun clearByApp() = replace("")

    fun replace(value: String) {
        changing {
            BaseInputConnection.removeComposingSpans(view.text)
            view.setText(value)
            view.setSelection(view.text.length)
        }
        if (framework.restartsOnAppEdit) {
            ime.post {
                journal.add("restart")
                client?.restarted(info)
            }
        }
    }

    val marked: String get() = text.substring(0, selectionEnd) + "|" + text.substring(selectionEnd)

    fun offeredAfterTheCursor(suggestion: String) {
        val at = selectionEnd
        changing {
            view.text.insert(at, suggestion)
            view.setSelection(at)
        }
    }

    fun tap(at: Int) = changing { view.setSelection(at) }

    fun select(start: Int, end: Int) = changing { view.setSelection(start, end) }

    val document: Editable get() = view.text

    protected fun changing(change: () -> Unit) {
        val before = view.text.toString()
        change()
        if (!framework.immediate) idle()
        if (batches == 0) report()
        if (before != view.text.toString()) reactions.forEach { it() }
    }

    private fun performed(action: Int): Boolean {
        journal.add("action $action")
        if (sendsOnAction) send()
        return true
    }

    private fun mark() = Mark(
        view.selectionStart,
        view.selectionEnd,
        BaseInputConnection.getComposingSpanStart(view.text),
        BaseInputConnection.getComposingSpanEnd(view.text)
    )

    private fun report() {
        val now = mark()
        if (now == latest) return
        val before = latest
        latest = now
        if (!framework.coalescesReports) {
            ime.post { deliver(Change(before, now)) }
            return
        }
        val waiting = merged
        merged = Change(waiting?.old ?: before, now)
        if (waiting == null) {
            ime.post {
                val change = checkNotNull(merged)
                merged = null
                deliver(change)
            }
        }
    }

    private fun deliver(change: Change) {
        val (old, new) = change
        journal.add("report ${new.start},${new.end},${new.composingStart},${new.composingEnd}")
        client?.selectionChanged(old.start, old.end, new.start, new.end, new.composingStart, new.composingEnd)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private companion object {
        const val WIDTH = 2000
        const val HEIGHT = 600
    }
}
