/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.os.SystemClock
import android.text.InputType
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import app.msime.android.core.MsimeEngine
import app.msime.android.engine.Departure
import app.msime.android.engine.PunctuationEdit
import app.msime.android.engine.activeMode
import app.msime.android.engine.appendCharacters
import app.msime.android.engine.chooseGridReading
import app.msime.android.engine.discardComposition
import app.msime.android.engine.forgetPunctuationPairs
import app.msime.android.engine.gridCaret
import app.msime.android.engine.gridSpelling
import app.msime.android.engine.inputKana
import app.msime.android.engine.interruptPunctuation
import app.msime.android.engine.keyedText
import app.msime.android.engine.leave
import app.msime.android.engine.letterCaret
import app.msime.android.engine.moveCaret
import app.msime.android.engine.moveGridCaret
import app.msime.android.engine.moveLetterCaret
import app.msime.android.engine.pickedText
import app.msime.android.engine.pressPunctuation
import app.msime.android.engine.punctuationDeleted
import app.msime.android.engine.punctuationSpace
import app.msime.android.engine.showSingleCharacters
import app.msime.android.engine.zhuyinActive
import app.msime.android.keyboard.ChineseMarks
import app.msime.android.keyboard.CursorStride
import app.msime.android.keyboard.JisKana
import app.msime.android.keyboard.KeyAction
import app.msime.android.keyboard.KeyboardLayouts
import app.msime.android.keyboard.Landing
import app.msime.android.keyboard.halfWidthOf
import app.msime.android.privacy.PrivacyGate
import app.msime.android.settings.NineKeyMarks
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.read

private const val AMOUNT_KEY = '$'
private const val ASCII_END = 128
private val VISIBLE_ASCII = '!'..'~'
private const val COMMAND_GUIDE = '/'
private const val DOUBLE_SPACE_TAPS = 2L

class InputController(
    private val engine: () -> MsimeEngine,
    private val editor: EditorGateway,
    private val languages: LanguageState,
    private val settings: SettingsStore,
    private val records: ServiceRecords,
    private val privacy: PrivacyGate,
    private val host: Host
) : KeyboardFeature,
    HardwareInput.Writer {
    interface Host {
        fun enterCommands(): Boolean = false

        fun refresh()

        fun showShift(active: Boolean)

        val pinyinMissing: Boolean

        fun turnCandidatePage(right: Boolean)

        fun committed(text: String)

        fun chosen(text: String)
    }

    private val shift = ShiftState(settings::keepUppercase, ::wantsCapital, SystemClock::uptimeMillis)

    val shiftOnce: Boolean get() = shift.active

    private val doubleSpace = DoubleSpacePeriod(
        editor,
        SystemClock::uptimeMillis,
        ViewConfiguration.getDoubleTapTimeout() * DOUBLE_SPACE_TAPS
    )

    var onKeyLimit: () -> Unit = {}

    val singleCharacterToggle: KeyboardFeature by lazy { SingleCharacterToggle(engine, this) }

    val gridKeyboard: KeyboardFeature by lazy {
        GridKeyboard(
            engine,
            this,
            NineKeyMarks(settings)::read,
            { settings.read(SettingKeys.AndroidPreeditCaret) }
        ) { languages.mode == MsimeEngine.MODE_CHINESE }
    }

    private val watch = CursorWatch()
    private val pairs = PairedMarks()
    private var sliding: SlideEraser? = null
    private var recording = false
    private var engineMayHoldPairs = false
    private var closed = false
    private var fieldId = 0

    private val composer = Composer({ engine().composing() }) { engine().leave(Departure.TEXT_INSERTED).text }

    override fun inputStarted(info: EditorInfo?, restarting: Boolean) {
        if (closed) return
        val sameField = info?.fieldId == fieldId
        fieldId = info?.fieldId ?: 0
        if (restarting) {
            if (!sameField) shift.startOver()
            if (!sameField || !watch.restsAt(editor.cursor())) {
                forgetPairs()
                doubleSpace.forget()
            }
            return
        }
        forgetRecords()
        shift.startOver()
        doubleSpace.forget()
    }

    override fun inputViewFinished() {
        if (closed) return
        leaveSpelling()
        shift.startOver()
        forgetRecords()
        doubleSpace.forget()
        records.flush()
    }

    override fun viewUpdated() = followShift()

    override fun selectionChanged(start: Int, end: Int, composingStart: Int, composingEnd: Int) {
        if (closed) return
        followShift()
        if (!engine().composing()) {
            if (start != end) pairs.selected(editor.selected())
            when {
                watch.selects(start, end) -> forgetTyping()
                sliding?.open == true -> Unit
                watch.moved(start, end) -> forgetRecords()
            }
            return
        }
        when {
            composingStart >= 0 && editor.placedInPreedit(start..end, composingStart..composingEnd) -> return

            composingStart >= 0 && start != composingEnd -> leaveSpelling(
                selection = start..end,
                composingStart = composingStart
            )

            composingStart < 0 && editor.preeditGone() -> abandonSpelling()

            composingStart >= 0 && start == end && editor.cursorInsidePreedit -> return caretToEnd()

            else -> return
        }
        forgetRecords()
        host.refresh()
    }

    override fun destroyed() {
        closed = true
    }

    fun keyDown(key: KeyAction, gesture: Int) {
        val continues = KeyboardLayouts.isSpaceTap(key, gesture) || KeyboardLayouts.isMarkTap(key, gesture)
        if (!continues) disarm()
        if (key != KeyAction.Shift) shift.partTaps()
        if (!KeyboardLayouts.isSpaceTap(key, gesture) && key != KeyAction.Delete) doubleSpace.forget()
    }

    fun disarm() {
        if (!closed) engine().interruptPunctuation()
    }

    val shiftLocked: Boolean get() = shift.locked

    fun toggleShift() {
        shift.toggle()
        host.showShift(shift.active)
    }

    fun followShift() = showingShift(shift::follow)

    private fun showingShift(change: () -> Unit) {
        val before = shift.active
        change()
        if (shift.active != before) host.showShift(shift.active)
    }

    private fun wantsCapital(): Boolean = !closed && settings.read(SettingKeys.AndroidAutoCapitalize) &&
        languages.mode == MsimeEngine.MODE_ENGLISH && editor.wantsCapital(engine().composing())

    fun letter(letter: Char, touched: Landing? = null) {
        records.letterKey()
        var typed = letter
        followShift()
        showingShift { if (shift.take()) typed = typed.uppercaseChar() }
        if (languages.direct || (languages.mode == MsimeEngine.MODE_CHINESE && host.pinyinMissing)) {
            commit(typed.toString())
        } else {
            land(touched)
            take(engine().inputLetterAsTyped(typed))
        }
    }

    private fun land(touched: Landing?) {
        touched?.neighbours?.forEach { engine().landNextLetter(it.key, it.odds) }
    }

    fun kana(key: KeyAction.Kana, action: Int) {
        if (key.tap.code < ASCII_END) return letter(key.typed(action))
        var typed = key.typed(action)
        if (shift.active) {
            typed = key.held
            showingShift(shift::release)
        }
        val mark = JisKana.asciiMark(typed)
        when {
            mark != null -> punctuation(mark)
            languages.direct -> commit(typed.toString())
            else -> take(engine().inputKana(typed))
        }
    }

    fun zhuyin(code: Char) {
        records.letterKey()
        take(engine().inputLetter(code))
    }

    fun code(char: Char) {
        val result = if (char.isDigit()) engine().inputDigit(char) else engine().inputLetter(char)
        when {
            result.accepted -> take(result)
            holdsOnlyAModeGuide() -> Unit
            char.isDigit() -> commit(char.toString())
            char != AMOUNT_KEY -> punctuation(char)
        }
    }

    private fun holdsOnlyAModeGuide() = engine().activeMode() != null && engine().raw().length == 1

    fun grid(key: KeyAction.Grid, gesture: Int, touched: Landing? = null) {
        when (key) {
            is KeyAction.Group -> group(key, gesture, touched)
            KeyAction.Separator -> separator()
        }
    }

    private fun group(key: KeyAction.Group, gesture: Int, touched: Landing?) {
        records.letterKey()
        if (gesture == KeyboardLayouts.ACTION_SWIPE_UP) take(engine().inputLetter(HELPCODE_SEPARATOR))
        land(touched)
        takeGridKey(engine().inputLetter(key.typed(gesture)))
    }

    fun chooseReading(index: Int) {
        choose(engine().chooseGridReading(index))
        host.refresh()
    }

    fun moveCaret(position: Int) {
        engine().moveGridCaret(position)
        host.refresh()
    }

    fun appendCharacters(on: Boolean) {
        engine().appendCharacters(on)
        host.refresh()
    }

    fun showSingleCharacters(only: Boolean) {
        engine().showSingleCharacters(only)
        host.refresh()
    }

    private fun takeGridKey(result: MsimeEngine.KeyResult) {
        take(result)
        if (result.accepted || !engine().composing()) return
        if (engine().gridSpelling().count { it != '\'' } >= MAX_GRID_KEYS) onKeyLimit()
    }

    private fun separator() {
        if (engine().composing()) take(engine().inputLetter('\'')) else punctuation('\'')
    }

    fun digit(digit: Char, action: Int, touched: Landing? = null) {
        val swipedUp = action == KeyboardLayouts.ACTION_SWIPE_UP
        when {
            digit == '0' -> if (swipedUp || !engine().composing()) literal("0") else space()

            swipedUp -> literal(digit.toString())

            digit == '1' && engine().composing() && languages.mode == MsimeEngine.MODE_CHINESE -> separator()

            digit == '1' -> punctuation(',')

            else -> {
                records.letterKey()
                land(touched)
                takeGridKey(engine().inputDigit(digit))
            }
        }
    }

    fun punctuation(ascii: Char, highlight: Int = 0) {
        if (!editor.connected) return
        val whole = engine().zhuyinActive() && engine().composing()
        val policy = editor.policy
        if (policy == TextPolicy.LITERAL) {
            if (whole) commit(ascii.toString()) else plain(ascii)
            return
        }
        if (ascii == COMMAND_GUIDE && enteredCommands()) return
        if (!engine().composing()) {
            if (steppedOver(pairs.closingsTypedBy(ascii))) return
            if (engineMayHoldPairs && pairsHere() && !untouchedSinceWritten()) forgetEnginePairs()
        }
        val drained = if (whole) composer.drain() else ""
        engine().writePunctuationAssist(
            smart = policy == TextPolicy.FULL && smartPunctuationWanted(),
            paired = pairingWanted() && editor.textAfter(1) != null
        )
        val composing = engine().composing()
        val leading = if (composing) {
            engine().candidates().getOrNull(highlight)?.let { engine().pickedText() + it.text }
        } else {
            null
        }
        val edit = engine().pressPunctuation(
            ascii,
            if (composing) "" else editor.textBefore(CONTEXT)?.plus(drained),
            editor.textAfter(CONTEXT),
            false,
            SystemClock.elapsedRealtime(),
            highlight
        )
        if (edit.closing.isNotEmpty()) engineMayHoldPairs = true
        apply(edit, composing, drained)
        if (leading != null && edit.insert.startsWith(leading)) host.committed(leading)
        if (drained.isNotEmpty()) host.committed(drained)
        if (whole) host.refresh()
    }

    private fun enteredCommands(): Boolean {
        if (engine().composing() || !settings.showsChinesePunctuation() || !host.enterCommands()) return false
        host.refresh()
        return true
    }

    override fun literal(text: String) {
        if (text.singleOrNull()?.let(::endsAddressSpelling) == true) return
        if (offered(text)) return
        if (text == COMMAND_GUIDE.toString() && editor.policy != TextPolicy.LITERAL && enteredCommands()) return
        val mark = chineseKeyboardMark(text)
        if (mark != null) return punctuation(mark)
        symbol(if (editor.policy == TextPolicy.LITERAL) text else engine().keyedText(text))
    }

    fun symbol(text: String) {
        if (!pairsHere()) return commit(text)
        if (!engine().composing() && steppedOver(listOf(text))) return
        val drawn = pairs.drawnPair(text)
        val opening = drawn?.first ?: text
        disarm()
        doubleSpace.forget()
        val composing = engine().composing()
        val prefix = composer.drain()
        val closing = drawn?.second ?: pairs.closingFor(text, prefix.ifEmpty { editor.textBefore(1) })
        val selected = editor.selected()
        val typedBefore = spaced(prefix)
        when {
            closing == null -> editor.commit(typedBefore + text)

            selected.isNotEmpty() -> editor.commit(typedBefore + opening + selected + closing)

            editor.textAfter(1) == null -> editor.commit(typedBefore + text)

            else -> {
                editor.commitPair(typedBefore + opening, closing)
                pairs.opened(closing)
                recording = true
            }
        }
        written()
        refreshAfterDrain(composing, prefix)
    }

    private fun pairsHere(): Boolean = pairingWanted() && editor.policy != TextPolicy.LITERAL

    private fun untouchedSinceWritten(): Boolean = editor.selected().isEmpty() && watch.restsAt(editor.cursor())

    private fun steppedOver(closings: List<String>): Boolean {
        if (!pairs.awaiting || !pairsHere() || !untouchedSinceWritten()) return false
        if (!pairs.steps(closings, editor.textAfter(1))) return false
        disarm()
        editor.stepOver()
        forgetEnginePairs()
        written()
        return true
    }

    private fun chineseKeyboardMark(text: String): Char? {
        val chineseMarks = languages.mode == MsimeEngine.MODE_CHINESE ||
            settings.locksEnglishKeysToChineseMarks(languages.mode)
        if (languages.inPassword || !chineseMarks) return null
        return ChineseMarks.ascii(text)
    }

    fun picked(text: String) {
        if (text.singleOrNull()?.let(::endsAddressSpelling) == true) return
        if (!offered(text)) symbol(text)
    }

    fun swiped(swipe: KeyAction.Swiped, modeCode: Char?) {
        if (modeCode != null) return code(modeCode)
        when (val typed = swipe.typed) {
            is KeyAction.Punctuation ->
                if (!endsAddressSpelling(typed.ascii) && !offered(swipe.symbol)) punctuation(typed.ascii)

            is KeyAction.Literal -> literal(typed.text)

            else -> Unit
        }
    }

    private fun offered(text: String): Boolean {
        val typed = text.singleOrNull()?.let(::asciiSymbol) ?: return false
        if (languages.direct || !engine().composing() || engine().zhuyinActive()) return false
        val result = engine().inputLetter(typed)
        if (result.accepted) take(result)
        return result.accepted
    }

    private fun asciiSymbol(char: Char): Char? {
        val ascii = halfWidthOf(char)
        return ascii.takeIf { it in VISIBLE_ASCII && !it.isLetterOrDigit() }
    }

    fun commit(text: String?) {
        if (text.isNullOrEmpty()) return
        disarm()
        doubleSpace.forget()
        val composing = engine().composing()
        val prefix = composer.drain()
        editor.commit(spaced(prefix) + text)
        written()
        refreshAfterDrain(composing, prefix)
    }

    fun paste(text: String) {
        if (text.isEmpty()) return
        disarm()
        doubleSpace.forget()
        val composing = engine().composing()
        val prefix = composer.drain()
        editor.paste(spaced(prefix), text)
        refreshAfterDrain(composing, prefix)
    }

    fun leaveForSwitch() {
        leaveSpelling(Departure.INPUT_SWITCHED)
        showingShift(shift::startOver)
    }

    fun startOver(restarting: Boolean) {
        if (editor.composingHere) leaveForSwitch()
        val stranded = engine().newInput()
        if (restarting && stranded.isNotEmpty()) keepPicked(stranded)
    }

    private fun keepPicked(picked: String) {
        if (editor.takenAway(picked)) return
        if (!editor.holds(picked)) {
            commitFromEngine(picked)
            return
        }
        editor.kept(picked)
        host.committed(picked)
    }

    fun selectHan(index: Int, last: Boolean) {
        disarm()
        choose(engine().selectHan(index, last))
        recordCommittedSelection(index)
        host.refresh()
    }

    fun select(index: Int) {
        choose(engine().select(index))
        recordCommittedSelection(index)
        host.refresh()
    }

    private fun recordCommittedSelection(index: Int) {
        if (engine().pickedText().isEmpty()) recordSelection(index)
    }

    fun replaceComposition(text: String) {
        disarm()
        val picked = engine().leave(Departure.REPLACED).text
        commitFromEngine(picked + text)
        host.refresh()
    }

    fun space() {
        val period = periodMark()
        if (period != null && !engine().composing() && doubleSpace.replace(period)) {
            engine().interruptPunctuation()
            written()
            return
        }
        typeSpace()
        if (period != null) doubleSpace.spaced() else doubleSpace.forget()
    }

    private fun periodMark(): String? {
        if (!settings.read(SettingKeys.AndroidDoubleSpacePeriod) || editor.policy != TextPolicy.FULL) return null
        return when (languages.mode) {
            MsimeEngine.MODE_CHINESE -> if (settings.showsChinesePunctuation()) "。" else ". "
            MsimeEngine.MODE_ENGLISH -> ". "
            else -> null
        }
    }

    private fun typeSpace() {
        if (engine().composing()) {
            choose(engine().spaceChoosing { recordSelection(0) })
            host.refresh()
            return
        }
        val policy = editor.policy
        if (policy == TextPolicy.LITERAL) {
            commit(" ")
            return
        }
        if (policy == TextPolicy.FULL) {
            val edit = engine().punctuationSpace(editor.textBefore(CONTEXT), false, SystemClock.elapsedRealtime())
            if (edit != null) {
                apply(edit, false)
                return
            }
        }
        commit(engine().space())
    }

    var cursorMoved = true
        private set

    val cursorStride: CursorStride
        get() = when {
            !engine().composing() -> CursorStride(editor.strideDp)
            slidesPages() -> CursorStride(PAGE_STRIDE_DP, hastens = false)
            else -> CursorStride(KEY_STRIDE_DP)
        }

    private fun slidesPages() = languages.mode != MsimeEngine.MODE_JAPANESE &&
        engine().letterCaret() == null && !editsGridReading()

    fun swipeSpace(gesture: Int) {
        if (gesture == KeyboardLayouts.ACTION_SWIPE_UP || gesture == KeyboardLayouts.ACTION_SWIPE_DOWN) {
            val down = gesture == KeyboardLayouts.ACTION_SWIPE_DOWN
            cursorMoved = !engine().composing() && editor.moveLine(down)
        } else {
            slideSideways(right = gesture == KeyboardLayouts.ACTION_SWIPE_RIGHT)
        }
    }

    private fun slideSideways(right: Boolean) {
        cursorMoved = true
        when {
            engine().composing() && languages.mode == MsimeEngine.MODE_JAPANESE -> {
                engine().moveCaret(if (right) 1 else -1)
                host.refresh()
            }

            engine().composing() -> moveKeyCaret(if (right) 1 else -1)

            else -> cursorMoved = editor.moveCursor(right)
        }
    }

    private fun moveKeyCaret(step: Int) {
        val composing = engine()
        cursorMoved = when {
            composing.letterCaret() != null -> composing.moveLetterCaret(step)

            editsGridReading() -> composing.gridCaret() + step >= 0 &&
                composing.moveGridCaret(composing.gridCaret() + step)

            else -> return host.turnCandidatePage(right = step > 0)
        }
        if (cursorMoved) host.refresh()
    }

    private fun caretToEnd() {
        editor.leaveCursorAlone()
        when {
            languages.mode == MsimeEngine.MODE_JAPANESE -> engine().moveCaret(engine().preedit().length)
            engine().letterCaret() != null -> engine().moveLetterCaret(engine().raw().length)
            editsGridReading() -> engine().moveGridCaret(engine().gridSpelling().length)
        }
        host.refresh()
    }

    private fun editsGridReading() = settings.keyboardType() in GRID_KEYBOARDS &&
        engine().activeMode() == null && !engine().zhuyinActive()

    fun delete(action: Int) {
        if (closed) return
        if (!engine().composing()) {
            if (action == KeyboardLayouts.ACTION_SWIPE_LEFT) return
            if (doubleSpace.undo()) written() else erase()
            return
        }
        if (action == KeyboardLayouts.ACTION_SWIPE_LEFT) {
            engine().discardComposition()
        } else {
            engine().backspace()
        }
        host.refresh()
    }

    fun canClear(spellingOnly: Boolean): Boolean = when {
        closed || editor.inputType == InputType.TYPE_NULL -> false
        spellingOnly -> engine().composing()
        else -> editor.hasTextBefore()
    }

    fun forgetReadAhead() = editor.forgetReadAhead()

    fun readAheadOfClear() {
        if (!closed && editor.inputType != InputType.TYPE_NULL && !engine().composing()) editor.readAhead()
    }

    fun eraser(): SlideEraser? {
        if (closed || editor.inputType == InputType.TYPE_NULL) return null
        if (!engine().composing()) {
            forgetTyping()
            return TextEraser.over(editor).also { sliding = it }
        }
        if (!spellingPinyin() || engine().pickedText().isNotEmpty()) return null
        return SpellingEraser.over(editor, engine(), host::refresh)
    }

    fun erased(restored: Boolean) {
        if (!restored) forgetRecords()
        host.refresh()
        followShift()
    }

    fun clear(spellingOnly: Boolean): Wiped? {
        if (closed || editor.inputType == InputType.TYPE_NULL || (spellingOnly && !engine().composing())) return null
        var spelling: Cleared.Spelling? = null
        if (engine().composing()) {
            spelling = Cleared.Spelling(engine().pickedText(), engine().raw())
            engine().discardComposition()
            host.refresh()
        }
        if (spellingOnly) return Wiped(spelling, null)
        forgetTyping()
        val taken = editor.clearBefore()
        if (taken == null && spelling == null) return null
        forgetRecords()
        host.refresh()
        return Wiped(null, taken?.let { ClearSweep(editor, it) })
    }

    fun canRecover(cleared: Cleared): Boolean = !closed && !engine().composing() &&
        (cleared !is Cleared.Text || editor.stillWhereCleared(cleared))

    fun arrived(cleared: Cleared.Text): Boolean = editor.arrived(cleared)

    fun recover(cleared: Cleared): Recovered? {
        if (!canRecover(cleared)) return null
        forgetTyping()
        var unconfirmed: Cleared.Text? = null
        when (cleared) {
            is Cleared.Text -> {
                if (!editor.putBack(cleared)) return null
                val spelling = cleared.spelling
                if (spelling == null) {
                    unconfirmed = cleared
                } else {
                    if (!editor.arrived(cleared)) return null
                    spellAgain(spelling)
                }
            }

            is Cleared.Spelling -> spellAgain(cleared)
        }
        host.refresh()
        return Recovered(unconfirmed)
    }

    private fun spellAgain(spelling: Cleared.Spelling) {
        if (spelling.picked.isNotEmpty()) commit(spelling.picked)
        spelling.keys.forEach {
            take(if (it.isUpperCase()) engine().inputLetterAsTyped(it) else engine().inputLetter(it))
        }
    }

    fun typedWithoutEngine(key: KeyAction, gesture: Int): Boolean {
        when {
            key is KeyAction.Direct -> editor.commit(key.char.toString())
            key == KeyAction.Delete && gesture != KeyboardLayouts.ACTION_SWIPE_LEFT -> editor.deleteCharacter()
            gesture != KeyboardLayouts.ACTION_TAP -> return false
            key == KeyAction.Space -> editor.commit(" ")
            key == KeyAction.Enter -> editor.enter()
            else -> return false
        }
        return true
    }

    private fun erase() {
        forgetTyping()
        val opening = emptyPairOpening()
        val deleted = if (opening > 0) {
            editor.deleteAround(opening, opening)
            true
        } else {
            editor.deleteCharacter()
        }
        if (!deleted) return forgetRecords()
        if (engineMayHoldPairs) {
            val before = editor.textBefore(PAIR_CONTEXT) ?: return forgetRecords()
            engine().punctuationDeleted(before)
        }
        written()
    }

    private fun emptyPairOpening(): Int {
        if (!pairs.awaiting || !pairsHere() || !untouchedSinceWritten()) return 0
        return pairs.emptyAround(editor.textBefore(2), editor.textAfter(1))
    }

    fun retype(): Boolean {
        if (engine().composing()) {
            engine().discardComposition()
            host.refresh()
        } else if (EditorTraits.takesNewline(editor.inputType)) {
            commit("\n")
        } else {
            return false
        }
        return true
    }

    fun enter() {
        if (engine().composing()) {
            val left = engine().leave(Departure.CONFIRMED)
            if (left.dropsShown) editor.discardComposing() else commitFromEngine(left.text)
            host.refresh()
            if (!left.passesKey) return
        }
        forgetRecords()
        editor.enter()
    }

    private fun endsAddressSpelling(typed: Char): Boolean {
        if (typed !in EditorTraits.addressBreaks(editor.inputType) || !spellingPinyin()) return false
        commitFromEngine(engine().leave(Departure.FIELD_LEFT).text)
        commit(typed.toString())
        host.refresh()
        return true
    }

    private fun spellingPinyin(): Boolean = languages.mode == MsimeEngine.MODE_CHINESE &&
        engine().composing() && engine().activeMode() == null && !engine().zhuyinActive()

    private fun plain(ascii: Char) {
        if (endsAddressSpelling(ascii)) return
        if (engine().composing()) {
            val result = engine().inputLetter(ascii)
            if (result.accepted) {
                take(result)
                return
            }
        }
        commit(ascii.toString())
    }

    private fun apply(edit: PunctuationEdit, composing: Boolean, drained: String = "") {
        if (edit.movesRight) {
            if (drained.isNotEmpty()) editor.commit(spaced(drained))
            editor.stepOver()
        } else {
            val insert = drained + edit.insert
            val text = if (composing || drained.isNotEmpty()) spaced(insert) else insert
            if (edit.replaces.isNotEmpty() && text.isNotEmpty() && edit.closing.isEmpty()) {
                editor.replaceBefore(edit.replaces.length, text)
            } else {
                if (edit.replaces.isNotEmpty()) editor.deleteBefore(edit.replaces.length)
                write(text, closingOf(edit, text))
            }
        }
        recording = true
        written()
        if (composing) host.refresh()
    }

    private fun closingOf(edit: PunctuationEdit, text: String): String {
        if (edit.closing.isNotEmpty()) return edit.closing
        if (!pairsHere() || edit.replaces.isNotEmpty() || text.isEmpty()) return ""
        if (editor.textAfter(1) == null) return ""
        return pairs.closingFor(text, editor.textBefore(1)).orEmpty()
    }

    private fun write(text: String, closing: String) {
        val selected = if (closing.isEmpty()) "" else editor.selected()
        if (selected.isNotEmpty()) {
            editor.commit(text + selected + closing)
        } else if (closing.isNotEmpty()) {
            editor.commitPair(text, closing)
            pairs.opened(closing)
        } else if (text.isNotEmpty()) {
            editor.commit(text)
        }
    }

    private fun smartPunctuationWanted(): Boolean = settings.read(SettingKeys.InputSmartPunctuation)

    private fun pairingWanted(): Boolean = settings.read(SettingKeys.InputPairedPunctuation)

    private fun spaced(text: String): String {
        val wanted = text.isNotEmpty() &&
            settings.read(SettingKeys.InputChineseAsciiSpacing) &&
            editor.policy == TextPolicy.FULL &&
            languages.mode != MsimeEngine.MODE_JAPANESE &&
            !engine().zhuyinActive()
        return if (wanted) editor.spaced(text) else text
    }

    private fun leaveSpelling(
        departure: Departure = Departure.FIELD_LEFT,
        selection: IntRange? = null,
        composingStart: Int = 0
    ) {
        if (!engine().composing()) return
        val discard = settings.read(SettingKeys.InputDiscardSpellingOnBlur)
        val picked = engine().pickedText()
        val left = engine().leave(departure)
        var placed = false
        var counted = false
        when {
            left.dropsShown -> editor.discardComposing()

            discard && (picked.isEmpty() || editor.takenAway(picked)) -> editor.discardComposing()

            discard -> {
                counted = editor.commit(spaced(picked))
                placed = counted
            }

            editor.showsSpelling(left.spelled) -> placed = editor.respell(left.spelled, selection, composingStart)

            editor.composingHere -> placed = editor.respell(left.text, selection, composingStart)

            departure == Departure.INPUT_SWITCHED && left.text.isNotEmpty() -> {
                counted = editor.commit(left.text)
                placed = counted
            }
        }
        editor.finishComposing()
        if (picked.isEmpty()) return
        if (!placed) return keepPicked(picked)
        if (!counted) editor.kept(picked)
        host.committed(picked)
    }

    private fun abandonSpelling() {
        val picked = engine().pickedText()
        editor.leaveCursorAlone()
        editor.finishComposing()
        engine().leave(Departure.FIELD_LEFT)
        if (picked.isNotEmpty()) keepPicked(picked)
    }

    private fun written() {
        if (recording) watch.wrote(editor.cursor())
    }

    private fun forgetRecords() {
        recording = false
        watch.clear()
        forgetTyping()
        forgetPairs()
    }

    private fun forgetPairs() {
        pairs.forget()
        forgetEnginePairs()
    }

    private fun forgetEnginePairs() {
        engine().forgetPunctuationPairs()
        engineMayHoldPairs = false
    }

    private fun forgetTyping() {
        editor.forgetWritten()
        engine().interruptPunctuation()
    }

    override fun composed(text: String) = choose(text)

    override fun keyed() = records.letterKey()

    override fun chose(index: Int) = recordSelection(index)

    fun hardwareKey(event: KeyEvent) {
        val typed = event.unicodeChar.toChar()
        val continues = KeyEvent.isModifierKey(event.keyCode) || (typed > ' ' && !typed.isLetterOrDigit())
        if (!continues) disarm()
    }

    override fun hardwarePunctuation(ascii: Char, literal: Boolean, highlight: Int) {
        if (!literal) return punctuation(ascii, highlight = highlight)
        if (highlight > 0 &&
            engine().composing()
        ) {
            commitFromEngine(engine().leave(Departure.TEXT_INSERTED, highlight).text)
        }
        plain(ascii)
    }

    override fun finish(highlight: Int) {
        if (!engine().composing()) return
        recordSelection(highlight)
        commitFromEngine(engine().leave(Departure.TEXT_INSERTED, highlight).text)
    }

    private fun take(result: MsimeEngine.KeyResult) {
        choose(result.commit)
        host.refresh()
    }

    private fun choose(text: String) {
        if (commitFromEngine(text)) host.chosen(text)
    }

    private fun commitFromEngine(text: String): Boolean {
        if (text.isEmpty() || !editor.commit(spaced(text))) return false
        written()
        host.committed(text)
        return true
    }

    private fun refreshAfterDrain(composing: Boolean, prefix: String) {
        if (prefix.isNotEmpty()) host.committed(prefix)
        if (composing) host.refresh()
    }

    private fun recordSelection(index: Int) {
        if (languages.mode == MsimeEngine.MODE_CHINESE) records.selected(index)
    }

    private companion object {
        const val KEY_STRIDE_DP = 12f
        const val PAGE_STRIDE_DP = 22f
        const val CONTEXT = 8
        const val PAIR_CONTEXT = 4096
        const val HELPCODE_SEPARATOR = '|'
        const val MAX_GRID_KEYS = 48
    }
}

internal fun MsimeEngine.spaceChoosing(chose: () -> Unit): String {
    val offered = candidates().isNotEmpty()
    val text = space()
    if (offered && (text.isNotEmpty() || !zhuyinActive()) && pickedText().isEmpty()) chose()
    return text
}
