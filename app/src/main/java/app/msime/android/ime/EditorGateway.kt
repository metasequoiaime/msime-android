/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.icu.text.BreakIterator
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper

private const val SPELLING_SEPARATORS = "' "

class EditorGateway(
    private val appConnection: () -> InputConnection?,
    private val appInfo: () -> EditorInfo?,
    private val onCommitted: (String) -> Unit = {}
) {
    private var composingLength = 0
    private var composed = ""
    private val preeditCursor = PreeditCursor()
    private var composedInto: InputConnection? = null
    private var written: String? = null
    private var surroundings: Pair<String, String>? = null

    var writes = 0
        private set

    interface OwnField {
        val view: View
        val info: EditorInfo

        fun act(): Boolean

        fun pressed(event: KeyEvent): Boolean
    }

    private class Inside(val field: OwnField, app: () -> InputConnection?) {
        val connection = object : InputConnectionWrapper(field.view.onCreateInputConnection(EditorInfo()), true) {
            override fun performEditorAction(action: Int): Boolean =
                field.act() || app()?.performEditorAction(action) == true

            override fun sendKeyEvent(event: KeyEvent): Boolean =
                field.pressed(event) || app()?.sendKeyEvent(event) == true
        }
    }

    private var inside: Inside? = null

    val ownField: Boolean get() = inside != null

    val info: EditorInfo? get() = inside?.field?.info ?: appInfo()

    fun moveInto(field: OwnField?) {
        composingLength = 0
        written = null
        ahead = null
        inside = field?.let { Inside(it, appConnection) }
    }

    private fun connection(): InputConnection? = inside?.connection ?: appConnection()

    class Taken(val before: String, val selected: String, val following: String)

    private var ahead: Pair<Int, Taken>? = null

    private fun writing(): InputConnection? {
        writes++
        return connection()
    }

    val composingHere: Boolean
        get() = composingLength > 0 && connection() === composedInto

    fun showsSpelling(spelling: String): Boolean =
        composingHere && spelling.isNotEmpty() && composed.filterNot { it in SPELLING_SEPARATORS } == spelling

    val connected: Boolean
        get() = connection() != null

    val inputType: Int
        get() = info?.inputType ?: 0

    val policy: TextPolicy
        get() = EditorTraits.textPolicy(inputType)

    fun commit(text: String): Boolean {
        val target = writing() ?: return false
        target.commitText(text, 1)
        composingLength = 0
        written = text
        onCommitted(text)
        return true
    }

    fun replaceBefore(count: Int, text: String): Boolean {
        val target = writing() ?: return false
        target.beginBatchEdit()
        target.deleteSurroundingText(count, 0)
        val committed = commit(text)
        target.endBatchEdit()
        return committed
    }

    fun wantsCapital(composing: Boolean): Boolean {
        val type = inputType
        if (!EditorTraits.takesAutoCapital(type)) return false
        if (composing) return type and InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS != 0
        return (connection()?.getCursorCapsMode(type) ?: 0) != 0
    }

    fun commitPair(opening: String, closing: String): Boolean {
        val target = writing() ?: return false
        target.beginBatchEdit()
        target.commitText(opening, 1)
        target.commitText(closing, 0)
        target.endBatchEdit()
        composingLength = 0
        written = opening
        onCommitted(opening + closing)
        return true
    }

    val target: Any? get() = connection()

    fun styledBefore(count: Int): CharSequence? =
        connection()?.getTextBeforeCursor(count, InputConnection.GET_TEXT_WITH_STYLES)

    fun deleteText(length: Int): Boolean {
        written = null
        return writing()?.deleteSurroundingText(length, 0) == true
    }

    fun putText(text: CharSequence): Boolean {
        written = null
        return writing()?.commitText(text, 1) == true
    }

    fun selected(): String = connection()?.getSelectedText(0)?.toString().orEmpty()

    fun deleteAround(before: Int, after: Int) {
        written = null
        writing()?.deleteSurroundingText(before, after)
    }

    fun stepOver() {
        val target = writing() ?: return
        val closing = textAfter(1)
        if (closing.isNullOrEmpty()) return
        target.beginBatchEdit()
        target.deleteSurroundingText(0, closing.length)
        target.commitText(closing, 1)
        target.endBatchEdit()
        written = closing
    }

    fun paste(typedBefore: String, pasted: String) {
        val target = writing() ?: return
        target.commitText(typedBefore + pasted, 1)
        composingLength = 0
        written = pasted
        if (typedBefore.isNotEmpty()) onCommitted(typedBefore)
    }

    fun compose(preedit: String, caret: Int? = null): Boolean {
        val inside = caret?.takeIf { it in preedit.indices }
        val onlyMoves = inside != null && composingHere && composed == preedit
        val target = writing()
        composingLength = preedit.length
        composed = preedit
        composedInto = target
        if (target == null) return false
        if (onlyMoves && placeCaret(target, inside)) return true
        preeditCursor.atEnd(preedit.length)
        val accepted = target.setComposingText(preedit, 1)
        if (inside != null) placeCaret(target, inside)
        return accepted
    }

    private fun placeCaret(target: InputConnection, caret: Int?): Boolean {
        if (caret == null || !holdsPreedit(target)) return false
        val start = cursor()?.minus(preeditBefore)?.takeIf { it >= 0 } ?: return false
        if (!target.setSelection(start + caret, start + caret)) return false
        preeditCursor.inside(composed.length, caret)
        return true
    }

    private fun holdsPreedit(target: InputConnection): Boolean {
        val before = target.getTextBeforeCursor(preeditBefore, 0)?.toString()
        val after = target.getTextAfterCursor(preeditAfter, 0)?.toString()
        return before != null && after != null && (before + after).equals(composed, ignoreCase = true)
    }

    val cursorInsidePreedit: Boolean get() = composingHere && preeditCursor.after > 0

    fun placedInPreedit(selection: IntRange, composing: IntRange): Boolean =
        composingHere && preeditCursor.placed(selection, composing)

    fun leaveCursorAlone() = preeditCursor.atEnd(composed.length)

    private fun endOfPreedit(target: InputConnection) {
        if (cursorInsidePreedit && holdsPreedit(target)) {
            cursor()?.let { it + preeditAfter }?.let { target.setSelection(it, it) }
        }
        preeditCursor.atEnd(composed.length)
    }

    private val preeditBefore: Int get() = composingLength - preeditAfter

    private val preeditAfter: Int get() = minOf(composingLength, preeditCursor.after)

    fun discardComposing() {
        composingLength = 0
        writing()?.setComposingText("", 1)
    }

    fun preeditGone(): Boolean {
        val target = connection()?.takeIf { composingLength > 0 && it === composedInto } ?: return false
        if (target.getTextBeforeCursor(preeditBefore, 0) == null) return false
        return !holdsPreedit(target)
    }

    fun settleComposing() {
        if (composingHere) discardComposing()
        composingLength = 0
    }

    fun respell(letters: String, selection: IntRange?, composingStart: Int): Boolean {
        val target = writing()?.takeIf { composingHere } ?: return false
        if (letters.isEmpty()) return false
        if (selection != null) leaveCursorAlone()
        if (letters == composed) return true
        val moved = cursorInsidePreedit
        if (selection == null) endOfPreedit(target)
        target.beginBatchEdit()
        val placed = if (selection == null) {
            respellBeforeCursor(target, letters, blindly = !moved)
        } else {
            respellAt(target, letters, selection, composingStart)
            true
        }
        target.endBatchEdit()
        return placed
    }

    private fun respellBeforeCursor(target: InputConnection, letters: String, blindly: Boolean): Boolean {
        target.finishComposingText()
        val before = target.getTextBeforeCursor(composed.length, 0)?.toString()
        if (before == null && !blindly) return false
        if (before != null && !before.equals(composed, ignoreCase = true)) return false
        target.deleteSurroundingText(composed.length, 0)
        target.commitText(letters, 1)
        return true
    }

    fun holds(text: String): Boolean {
        val target = connection() ?: return false
        val around = target.getTextBeforeCursor(HELD_WINDOW, 0)?.toString().orEmpty() +
            target.getTextAfterCursor(HELD_WINDOW, 0)?.toString().orEmpty()
        return text in around
    }

    fun blank(): Boolean {
        val target = connection() ?: return false
        return target.getTextBeforeCursor(1, 0)?.isEmpty() == true &&
            target.getTextAfterCursor(1, 0)?.isEmpty() == true &&
            target.getSelectedText(0).isNullOrEmpty()
    }

    fun rememberSurroundings() {
        surroundings = around(preeditBefore, preeditAfter)
    }

    fun takenAway(picked: String): Boolean = blank() ||
        (!holds(picked) && surroundings.let { it != null && around(0, 0).let { now -> now != null && now != it } })

    private fun around(typedBefore: Int, typedAfter: Int): Pair<String, String>? {
        val target = connection() ?: return null
        val before = target.getTextBeforeCursor(HELD_WINDOW, 0) ?: return null
        val after = target.getTextAfterCursor(SURROUNDING_WINDOW + typedAfter, 0) ?: return null
        return before.toString().dropLast(typedBefore).takeLast(SURROUNDING_WINDOW) to
            after.toString().drop(typedAfter)
    }

    fun kept(text: String) {
        written = text
        onCommitted(text)
    }

    private fun respellAt(target: InputConnection, letters: String, selection: IntRange, composingStart: Int) {
        val grown = letters.length - composed.length
        val composingEnd = composingStart + composed.length
        fun moved(position: Int) = when {
            position <= composingStart -> position
            position >= composingEnd -> position + grown
            else -> minOf(position, composingStart + letters.length)
        }
        target.setComposingText(letters, 1)
        target.finishComposingText()
        target.setSelection(moved(selection.first), moved(selection.last))
    }

    fun finishComposing() {
        val target = writing()
        target?.let(::endOfPreedit)
        composingLength = 0
        target?.finishComposingText()
    }

    fun deleteBefore(count: Int = 1) {
        written = null
        writing()?.deleteSurroundingText(count, 0)
    }

    fun deleteCharacter(): Boolean {
        written = null
        val target = writing() ?: return false
        if (!target.getSelectedText(0).isNullOrEmpty()) return target.commitText("", 1)
        val length = lastCharacterLength(textBefore(CHARACTER_WINDOW).orEmpty())
        if (length > 0 && target.deleteSurroundingText(length, 0)) return true
        if (composingLength == 0) tap(KeyEvent.KEYCODE_DEL)
        return false
    }

    fun hasTextBefore(): Boolean {
        val target = connection() ?: return false
        return !target.getTextBeforeCursor(1, 0).isNullOrEmpty() || !target.getSelectedText(0).isNullOrEmpty()
    }

    fun readAhead() {
        val target = connection() ?: return
        ahead = take(target)?.let { writes to it }
    }

    fun forgetReadAhead() {
        ahead = null
    }

    fun clearBefore(): Taken? {
        written = null
        val ready = ahead?.takeIf { it.first == writes }?.second
        ahead = null
        val target = writing() ?: return null
        endOfPreedit(target)
        target.beginBatchEdit()
        composingLength = 0
        target.finishComposingText()
        val taken = ready?.takeIf { stillThere(target, it) } ?: take(target)
        if (taken != null) {
            if (taken.selected.isNotEmpty()) target.commitText("", 1)
            if (taken.before.isNotEmpty()) target.deleteSurroundingText(taken.before.length, 0)
        }
        target.endBatchEdit()
        return taken
    }

    private fun stillThere(target: InputConnection, taken: Taken): Boolean {
        val tail = target.getTextBeforeCursor(TAIL_CHECK, 0)?.toString().orEmpty()
        return tail == taken.before.takeLast(TAIL_CHECK)
    }

    private fun take(target: InputConnection): Taken? {
        val selected = target.getSelectedText(0)?.toString().orEmpty()
        val before = target.getTextBeforeCursor(CLEAR_CHUNK, 0)?.toString().orEmpty()
        if (selected.isEmpty() && before.isEmpty()) return null
        return Taken(before, selected, following(target))
    }

    fun leftover(following: String): String? {
        val target = connection() ?: return null
        if (!target.getSelectedText(0).isNullOrEmpty()) return null
        val before = target.getTextBeforeCursor(CLEAR_CHUNK, 0)?.toString().orEmpty()
        return before.takeIf { it.isEmpty() || following(target) == following }
    }

    fun deleteLeftover(length: Int): Boolean = writing()?.deleteSurroundingText(length, 0) == true

    fun stillWhereCleared(removed: Cleared.Text): Boolean {
        val target = connection() ?: return false
        return !hasTextBefore() && following(target) == removed.following
    }

    private fun following(target: InputConnection): String =
        target.getTextAfterCursor(PUT_BACK_WINDOW, 0)?.toString().orEmpty()

    fun putBack(removed: Cleared.Text): Boolean {
        val target = writing() ?: return false
        written = null
        val start = removed.before.length
        target.beginBatchEdit()
        val accepted = target.commitText(removed.before + removed.selected, 1)
        if (accepted) target.setSelection(start, start + removed.selected.length)
        target.endBatchEdit()
        return accepted
    }

    fun arrived(removed: Cleared.Text): Boolean {
        val target = connection() ?: return false
        val before = removed.before.takeLast(PUT_BACK_WINDOW)
        return target.getTextBeforeCursor(before.length, 0)?.toString().orEmpty() == before &&
            following(target) == removed.following &&
            target.getSelectedText(0)?.toString().orEmpty() == removed.selected
    }

    private fun lastCharacterLength(text: String): Int {
        if (text.isEmpty()) return 0
        val characters = BreakIterator.getCharacterInstance()
        characters.setText(text)
        characters.last()
        return text.length - characters.previous()
    }

    fun textBefore(count: Int): String? {
        val composing = preeditBefore
        return connection()?.getTextBeforeCursor(count + composing, 0)?.toString()?.dropLast(composing)
    }

    fun textAfter(count: Int): String? {
        val composing = preeditAfter
        return connection()?.getTextAfterCursor(count + composing, 0)?.toString()?.drop(composing)
    }

    fun spaced(text: String): String = CjkSpacing.pad(text, textBefore(2) ?: written.orEmpty(), textAfter(2).orEmpty())

    fun forgetWritten() {
        written = null
    }

    fun committedBefore(characters: Int): String {
        val before = connection()?.getTextBeforeCursor(characters * 2 + preeditBefore, 0)?.toString().orEmpty()
        val committed = before.dropLast(preeditBefore)
        val kept = minOf(characters, committed.codePointCount(0, committed.length))
        return committed.substring(committed.offsetByCodePoints(committed.length, -kept))
    }

    fun cursor(): Int? {
        val target = connection() ?: return null
        return placedCursor(target)
            ?: target.getExtractedText(ExtractedTextRequest(), 0)
                ?.let { it.startOffset + minOf(it.selectionStart, it.selectionEnd) }
    }

    private fun placedCursor(target: InputConnection): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val around = target.getSurroundingText(0, 0, 0) ?: return null
        return if (around.offset < 0) null else around.offset + around.selectionStart
    }

    private fun hidesItsText(): Boolean = inputType == InputType.TYPE_NULL ||
        (blank() && connection()?.getExtractedText(ExtractedTextRequest(), 0) == null)

    var strideDp = UNREAD_STRIDE_DP
        private set

    fun moveLine(down: Boolean): Boolean {
        if (ownField || (inputType != InputType.TYPE_NULL && !EditorTraits.takesNewline(inputType))) return false
        val beyond = (if (down) textAfter(CHARACTER_WINDOW) else textBefore(CHARACTER_WINDOW))
            ?.takeUnless { hidesItsText() }
        if (beyond?.isEmpty() == true) return false
        tap(if (down) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP)
        return true
    }

    fun moveCursor(right: Boolean): Boolean {
        val beside = (if (right) textAfter(CHARACTER_WINDOW) else textBefore(CHARACTER_WINDOW))
            ?.takeUnless { hidesItsText() }
        val selected = selected().length
        if (beside?.isEmpty() == true && selected == 0) return false
        strideDp = beside?.let { strideOver(if (right) it.first() else it.last()) } ?: UNREAD_STRIDE_DP
        val start = beside?.let { cursor() }?.takeIf { it >= 0 }
        if (beside == null || start == null) {
            tap(if (right) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
            return true
        }
        val to = when {
            selected > 0 -> if (right) start + selected else start
            right -> start + firstCharacterLength(beside)
            else -> start - lastCharacterLength(beside)
        }
        written = null
        return writing()?.setSelection(to, to) == true
    }

    fun enter() {
        written = null
        val target = writing() ?: return
        val action = EditorTraits.enterAction(info?.imeOptions ?: EditorInfo.IME_ACTION_NONE)
        if (action != null) {
            target.performEditorAction(action)
        } else {
            tap(KeyEvent.KEYCODE_ENTER)
        }
    }

    private fun strideOver(character: Char) = if (character >= FIRST_WIDE) WIDE_STRIDE_DP else NARROW_STRIDE_DP

    private fun tap(code: Int) {
        written = null
        val target = writing() ?: return
        target.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        target.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private companion object {
        const val CHARACTER_WINDOW = 64
        const val FIRST_WIDE = '\u2E80'
        const val WIDE_STRIDE_DP = 15f
        const val NARROW_STRIDE_DP = 9f
        const val UNREAD_STRIDE_DP = 12f
        const val CLEAR_CHUNK = 70_000
        private const val TAIL_CHECK = 64
        const val PUT_BACK_WINDOW = 512
        const val HELD_WINDOW = 512
        const val SURROUNDING_WINDOW = 256
    }
}
