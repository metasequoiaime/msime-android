package app.msime.android.settings.ui

import android.content.Context
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.msime.android.R
import app.msime.android.credentials.CredentialEditor
import app.msime.android.credentials.CredentialStatus
import app.msime.android.services.SecretSave
import app.msime.android.services.boundHost
import app.msime.android.services.confirmSecret
import app.msime.android.services.heldForAnotherAddress
import app.msime.android.services.saveSecret
import app.msime.android.services.targetHost
import app.msime.android.settings.KeyChord
import app.msime.android.settings.ProxyAddress
import app.msime.android.settings.SettingCatalog
import app.msime.android.settings.SettingControl
import app.msime.android.settings.SettingEntry
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingNeeds
import app.msime.android.settings.SettingsStore
import app.msime.android.theme.Design
import app.msime.android.theme.DesignKeyCaps
import app.msime.android.theme.DesignRows
import app.msime.android.theme.DesignSegmented
import app.msime.android.theme.FontLibrary
import app.msime.android.theme.Fonts
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import app.msime.android.theme.designChip
import com.google.android.material.chip.ChipGroup

fun interface WriteRule {
    fun write(value: Any, revert: () -> Unit, apply: () -> Unit)
}

class SettingRows(
    private val context: Context,
    private val display: TraditionalDisplay,
    private val rules: Map<String, WriteRule>,
    private val importFont: (SettingEntry) -> Unit,
    private val changed: (SettingEntry) -> Unit,
    private val replacements: Map<String, () -> String?> = emptyMap(),
    private val notes: Map<String, () -> String?> = emptyMap(),
    private val prompts: ConsentPrompts = ConsentPrompts(context),
    private val prerequisites: Prerequisites = Prerequisites(context),
    private val revealed: String? = null,
    private val neighbours: Set<String> = emptySet(),
    private val refreshed: () -> Unit = {},
    private val preview: (Map<String, Int>) -> Unit = {},
    private val automaticHeight: () -> Int = { 0 },
    private val tryOut: (String, View) -> Unit = { _, _ -> },
    private val openCredentials: (Context) -> CredentialEditor = { CredentialEditor.open(it) }
) {
    private val preferences = SettingsStore(context).raw()
    private val dialogs = Dialogs(context, display)
    private val gated = mutableListOf<Gated>()
    private var syncing = false
    private val sliders = mutableListOf<SliderRow>()
    private val segments = mutableListOf<Pair<DesignSegmented, () -> Int>>()
    private val followers = mutableListOf<() -> Unit>()
    private val anchors = mutableMapOf<String, View>()

    private class Gated(
        val entry: SettingEntry,
        val holder: LinearLayout,
        val control: View,
        val reason: TextView,
        val descriptions: Map<View, CharSequence?>
    ) {
        val surfaces: Map<View, Int> = listOf(control, (control as? ViewGroup)?.getChildAt(0)).filterNotNull()
            .associateWith { it.minimumHeight }
    }

    fun change(entry: SettingEntry, value: Any, after: () -> Unit = {}) {
        write(entry, value, after = after)
    }

    fun change(changes: List<Pair<SettingEntry, Any>>) {
        for ((entry, value) in changes) if (stored(entry) != value) write(entry, value)
    }

    fun stored(entry: SettingEntry): Any = StoredSettings.read(preferences, entry)

    fun state(entry: SettingEntry): Prerequisite = prerequisites.of(entry)

    fun absent(entry: SettingEntry): Boolean {
        val state = prerequisites.of(entry)
        return entry.key != revealed && (state.hidden || state.decidedBy(neighbours))
    }

    fun follow(holder: View, entries: List<SettingEntry>, show: () -> Unit) {
        entries.forEach { anchors[it.key] = holder }
        followers.add(show)
        show()
    }

    fun refresh() {
        syncing = true
        for (row in gated) {
            val toggle = if (row.entry.isSwitch()) descendant(row.control) else null
            toggle?.isChecked = StoredSettings.read(preferences, row.entry) == true
        }
        syncing = false
        sliders.forEach(SliderRow::sync)
        segments.forEach { (view, current) -> view.select(current()) }
        gated.forEach(::render)
        followers.forEach { it() }
        refreshed()
    }

    fun add(parent: LinearLayout, entry: SettingEntry): View {
        val row = when (val control = entry.control) {
            is SettingControl.Switch -> switch(entry)

            is SettingControl.Choice -> choice(entry, control)

            is SettingControl.Range ->
                if (SettingSliders.covers(entry)) slider(entry, control) else range(entry, control)

            is SettingControl.Flags -> flags(entry, control)

            is SettingControl.Text -> text(entry)

            is SettingControl.Selection -> selection(entry, control)

            is SettingControl.TextList -> textList(entry)

            is SettingControl.Table -> text(entry)

            SettingControl.Secret -> secret(entry)
        }
        val holder = LinearLayout(context)
        holder.orientation = LinearLayout.VERTICAL
        holder.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        holder.tag = entry.key
        holder.addView(row)
        val reason = caption("")
        reason.setPadding(reason.paddingLeft, 0, reason.paddingRight, Ui.dp(context, Design.ROW_COLUMN_VERTICAL_DP))
        holder.addView(reason)
        parent.addView(holder)
        val descriptions = targets(row).associateWith { it.contentDescription }
        val added = Gated(entry, holder, row, reason, descriptions)
        gated.add(added)
        render(added)
        return holder
    }

    private fun SettingEntry.isSwitch(): Boolean = control.let {
        it is SettingControl.Switch || (it is SettingControl.Choice && it.values.all { value -> value is Boolean })
    }

    private fun tree(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(tree(view.getChildAt(i)))
    }

    private fun targets(view: View): List<View> = tree(view).filter { it.isClickable || it is CompoundButton }.toList()

    private fun render(row: Gated) {
        val state = prerequisites.of(row.entry)
        row.holder.visibility = if (absent(row.entry)) View.GONE else View.VISIBLE
        row.control.alpha = if (state.stopped) UNAVAILABLE_ALPHA else 1f
        tree(row.control).forEach { it.isEnabled = !state.stopped }
        val message = state.message
        val said = tree(row.control).filterIsInstance<TextView>()
            .filterNot { it is CompoundButton }
            .joinToString(" ") { it.text }
        for ((target, description) in row.descriptions) {
            target.contentDescription = if (state.stopped) {
                display.text(context.getString(R.string.setting_unavailable, said, message))
            } else {
                description
            }
        }
        val explained = message.isNotEmpty()
        row.surfaces.forEach { (view, height) -> view.minimumHeight = if (explained) 0 else height }
        row.reason.text = message
        row.reason.visibility = if (explained) View.VISIBLE else View.GONE
    }

    private fun stopped(entry: SettingEntry): Boolean = prerequisites.of(entry).stopped

    private fun write(entry: SettingEntry, value: Any, revert: () -> Unit = {}, after: () -> Unit = {}) {
        val apply = {
            val before = prompts.notices.pending()
            holdingStill(entry) {
                StoredSettings.write(preferences, entry, value)
                if (value == true) turnOff(SettingNeeds.turnsOff(entry.key))
                after()
                refresh()
                changed(entry)
                prompts.refresh()
            }
            for (feature in prompts.notices.pending() - before.toSet()) {
                prompts.ask(feature, entry.notice, declined = revert, around = { holdingStill(entry, it) })
            }
        }
        val rule = rules[entry.key]
        if (rule == null) apply() else rule.write(value, revert, apply)
    }

    private fun holdingStill(entry: SettingEntry, change: () -> Unit) {
        val row = gated.firstOrNull { it.entry.key == entry.key }?.holder ?: anchors[entry.key]
        val scroll = generateSequence(row?.parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull()
        if (row == null || scroll == null) return change()
        fun top() = Rect().also { scroll.offsetDescendantRectToMyCoords(row, it) }.top
        val from = top() - scroll.scrollY
        change()
        scroll.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                scroll.viewTreeObserver.removeOnPreDrawListener(this)
                scroll.scrollTo(0, top() - from)
                return true
            }
        })
    }

    private fun turnOff(keys: List<String>) {
        for (other in SettingCatalog.entries.filter { it.key in keys }) {
            StoredSettings.write(preferences, other, false)
        }
    }

    private fun switch(entry: SettingEntry): View {
        var toggle: CompoundButton? = null
        val current = StoredSettings.read(preferences, entry) == true
        val row = Ui.switchRow(context, entry.title, entry.summary, current) { checked ->
            val button = toggle ?: return@switchRow
            if (syncing) return@switchRow
            if (stopped(entry)) {
                syncing = true
                button.isChecked = StoredSettings.read(preferences, entry) == true
                syncing = false
                return@switchRow
            }
            val revert = { button.isChecked = !checked }
            write(entry, checked, revert)
        }
        toggle = descendant(row)
        toggle?.contentDescription = display.text(entry.title)
        return row
    }

    private fun descendant(view: View): CompoundButton? {
        if (view is CompoundButton) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { descendant(view.getChildAt(it)) }
    }

    private fun value(
        entry: SettingEntry,
        shown: () -> String,
        endIcon: Int = R.drawable.ic_design_arrow_drop_down,
        onClick: (refresh: () -> Unit) -> Unit
    ): View {
        val holder = LinearLayout(context)
        holder.orientation = LinearLayout.VERTICAL
        holder.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        var label: TextView? = null
        val refresh = { label?.text = display.text(shown()) }
        label = Ui.valueRow(holder, context, entry.title, shown(), endIcon) {
            if (!stopped(entry)) onClick(refresh)
        }
        val note = notes[entry.key]?.invoke()
        if (!note.isNullOrEmpty()) holder.addView(caption(note))
        followers.add(refresh)
        return holder
    }

    private fun caption(text: String): TextView {
        val view = TextView(context)
        view.text = text
        view.textSize = Design.SUPPORTING_SP
        view.typeface = Ui.regular(context)
        view.setTextColor(Ui.attrColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant))
        view.setPadding(
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, 2f),
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, 6f)
        )
        return view
    }

    private fun choice(entry: SettingEntry, control: SettingControl.Choice): View {
        if (entry.key in SEGMENTED) return segment(entry, control)
        if (control.values.all { it is Boolean }) return switch(entry)
        fun index() = control.values.indexOf(StoredSettings.read(preferences, entry))
        fun replacement() = replacements[entry.key]?.invoke()
        val shown = {
            replacement() ?: control.labels.getOrElse(index()) { StoredSettings.read(preferences, entry).toString() }
        }
        return value(entry, shown) { refresh ->
            val checked = if (replacement() == null) index() else -1
            val refused = prerequisites.of(entry).options
            val disabled = control.values.indices.filter { control.values[it] in refused }
                .associateWith { refused.getValue(control.values[it]) }
            dialogs.pick(entry.title, control.labels, checked, disabled) { which ->
                write(entry, control.values[which], after = refresh)
            }
        }
    }

    private fun segment(entry: SettingEntry, control: SettingControl.Choice): View {
        val colors = Design.colors(context)
        val holder = LinearLayout(context)
        holder.orientation = LinearLayout.VERTICAL
        holder.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        holder.setPadding(
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, Design.ROW_COLUMN_VERTICAL_DP),
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, Design.ROW_COLUMN_VERTICAL_DP)
        )
        if (entry.title.isNotEmpty()) {
            val title = TextView(context)
            title.text = entry.title
            title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, Design.ROW_TITLE_SP)
            title.typeface = Ui.regular(context)
            title.setTextColor(colors.onSurface)
            title.includeFontPadding = false
            holder.addView(title)
        }
        val order = control.values.indices.sortedBy { control.values[it] != TYPED_KEYS }
        fun index() = order.indexOf(control.values.indexOf(StoredSettings.read(preferences, entry)).coerceAtLeast(0))
        val view = DesignSegmented(context)
        view.show(order.map(control.labels::get), index()) { which ->
            write(entry, control.values[order[which]], after = { view.select(which) })
        }
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = Ui.dp(context, 10f)
        holder.addView(view, params)
        segments.add(view to ::index)
        return holder
    }

    private fun range(entry: SettingEntry, control: SettingControl.Range): View {
        fun current() = StoredSettings.read(preferences, entry) as Long
        val shown = {
            control.labels.getOrNull(control.choices.indexOf(current())) ?: "${current()}${control.unit}"
        }
        return value(entry, shown) { refresh ->
            if (control.choices.isEmpty()) {
                val steps = IntProgression.fromClosedRange(control.min.toInt(), control.max.toInt(), control.step)
                dialogs.slide(entry.title, control.max.toInt(), steps, current().toInt(), control.unit) {
                    write(entry, it.toLong(), after = refresh)
                }
            } else {
                val labels = control.labels.ifEmpty { control.choices.map { "$it${control.unit}" } }
                dialogs.pick(entry.title, labels, control.choices.indexOf(current())) { which ->
                    write(entry, control.choices[which], after = refresh)
                }
            }
        }
    }

    private fun slider(entry: SettingEntry, control: SettingControl.Range): View {
        val row = SliderRow(
            context,
            display,
            entry.title,
            notes[entry.key]?.invoke() ?: entry.summary,
            SettingSliders.scale(entry, control, automaticHeight),
            control.default,
            current = { StoredSettings.read(preferences, entry) as Long },
            words = { SettingSliders.words(context, entry, control, it, automaticHeight) },
            preview = { pending ->
                preview(if (pending == null) emptyMap() else mapOf(entry.storage to pending.toInt()))
            },
            commit = { write(entry, it) },
            released = { if (SettingSliders.tries(entry) && !stopped(entry)) tryOut(entry.key, it) },
            names = SettingSliders.names(entry)
        )
        sliders.add(row)
        return row
    }

    private fun flags(entry: SettingEntry, control: SettingControl.Flags): View {
        val colors = Design.colors(context)
        val holder = LinearLayout(context)
        holder.orientation = LinearLayout.VERTICAL
        holder.minimumHeight = Ui.dp(context, Design.ROW_MIN_HEIGHT_DP)
        holder.setPadding(
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, Design.ROW_COLUMN_VERTICAL_DP),
            Ui.dp(context, Design.ROW_INSET_DP),
            Ui.dp(context, Design.ROW_COLUMN_VERTICAL_DP)
        )
        val title = TextView(context)
        title.text = entry.title
        title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, Design.ROW_TITLE_SP)
        title.typeface = Ui.regular(context)
        title.setTextColor(colors.onSurface)
        title.includeFontPadding = false
        DesignRows.lineHeight(title, Design.ROW_TITLE_SP, 1.4f)
        holder.addView(title)
        val group = ChipGroup(context)
        group.chipSpacingHorizontal = Ui.dp(context, 8f)
        group.chipSpacingVertical = Ui.dp(context, 8f)
        val groupParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        groupParams.topMargin = Ui.dp(context, 10f)
        holder.addView(group, groupParams)
        control.labels.forEachIndexed { index, label ->
            val bit = 1 shl index
            val chosen = (StoredSettings.read(preferences, entry) as Int) and bit != 0
            val chip = designChip(context, label, chosen) { checked ->
                val bits = StoredSettings.read(preferences, entry) as Int
                write(entry, if (checked) bits or bit else bits and bit.inv())
            }
            group.addView(chip)
        }
        return holder
    }

    private fun text(entry: SettingEntry): View = when (entry.editor) {
        "font" -> font(entry)

        "color" -> color(entry)

        "chord" -> chord(entry)

        "proxy" -> freeText(entry) {
            if (it.isBlank()) "" else ProxyAddress.parse(it)?.toString()
        }

        else -> freeText(entry) { it.trim() }
    }

    private fun freeText(entry: SettingEntry, accept: (String) -> String?): View {
        val shown = { (stored(entry) as String).ifEmpty { context.getString(R.string.not_set) } }
        return value(entry, shown, R.drawable.ic_design_edit) { refresh -> edit(entry, refresh, accept) }
    }

    private fun edit(entry: SettingEntry, refresh: () -> Unit, accept: (String) -> String?) {
        dialogs.text(entry.title, stored(entry) as String) { typed ->
            val accepted = accept(typed)
            if (accepted == null) {
                dialogs.message(entry.title, context.getString(R.string.invalid_value))
            } else {
                write(entry, accepted, after = refresh)
            }
        }
    }

    private fun chord(entry: SettingEntry): View {
        val caps = DesignKeyCaps(context)
        val show = { caps.show(KeyChord.caps(stored(entry) as String), context.getString(R.string.not_set)) }
        show()
        return Ui.row(context, 0, entry.title, entry.summary, caps) {
            if (!stopped(entry)) {
                edit(entry, show) { if (it.isBlank()) "" else KeyChord.parse(it.trim())?.text() }
            }
        }
    }

    private fun color(entry: SettingEntry): View {
        val values = listOf(AUTO_COLOR) + ThemeManager.PRESET_COLORS.map { "#%06X".format(it and 0xFFFFFF) }
        val labels =
            listOf(context.getString(R.string.follow_theme)) +
                context.resources.getStringArray(R.array.theme_preset_names)
        fun current() = StoredSettings.read(preferences, entry) as String
        val shown = { labels.getOrElse(values.indexOf(current())) { current() } }
        return value(entry, shown) { refresh ->
            dialogs.pick(entry.title, labels, values.indexOf(current())) {
                write(entry, values[it], after = refresh)
            }
        }
    }

    private fun font(entry: SettingEntry): View {
        val default = (entry.control as SettingControl.Text).default
        val library = Fonts.library(context)
        fun values() = listOf(default, Fonts.SYSTEM) + library.choices()
        fun label(choice: String) = when (choice) {
            default -> default.ifEmpty { context.getString(R.string.follow_chinese_font) }
            Fonts.SYSTEM -> context.getString(R.string.system_font)
            else -> choice.removePrefix(FontLibrary.PREFIX)
        }
        fun current() = (StoredSettings.read(preferences, entry) as String).takeIf { it in values() } ?: default
        return value(entry, { label(current()) }) { refresh ->
            val choices = values()
            val labels = choices.map(::label) + context.getString(R.string.import_font)
            dialogs.pick(entry.title, labels, choices.indexOf(current())) { which ->
                if (which == choices.size) importFont(entry) else write(entry, choices[which], after = refresh)
            }
        }
    }

    private fun separator(): String = context.getString(R.string.list_separator)

    private fun selection(entry: SettingEntry, control: SettingControl.Selection): View {
        fun current() = (StoredSettings.read(preferences, entry) as List<*>).map { it.toString() }
        val shown = { current().joinToString(separator()) { control.labels[control.values.indexOf(it)] } }
        return value(entry, shown) { refresh ->
            val chosen = BooleanArray(control.values.size) { control.values[it] in current() }
            dialogs.pickMany(entry.title, control.labels, chosen) { picked ->
                val values = control.values.filterIndexed { index, _ -> picked[index] }
                write(entry, values.take(control.max), after = refresh)
            }
        }
    }

    private fun textList(entry: SettingEntry): View {
        fun current() = (StoredSettings.read(preferences, entry) as List<*>).map { it.toString() }
        val shown = { current().joinToString(separator()).ifEmpty { context.getString(R.string.not_set) } }
        return value(entry, shown) { refresh ->
            dialogs.text(entry.title, current().joinToString("\n"), lines = 4) { typed ->
                val values = typed.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                write(entry, values, after = refresh)
            }
        }
    }

    private fun secret(entry: SettingEntry): View {
        val credentials = openCredentials(context)
        val settings = SettingsStore(context)
        fun moved() = credentials.heldForAnotherAddress(entry.key, settings)
        val shown = {
            val status = credentials.status(entry.key)
            when {
                status == CredentialStatus.Unreadable -> context.getString(R.string.secret_unreadable)

                status !is CredentialStatus.Filled -> context.getString(R.string.not_set)

                moved() -> context.getString(
                    R.string.secret_moved,
                    credentials.boundHost(entry.key) ?: context.getString(R.string.not_set),
                    targetHost(entry.key, settings)
                )

                else -> context.getString(R.string.secret_filled, status.lastFour)
            }
        }
        return value(entry, shown) { refresh ->
            fun settle(result: SecretSave) {
                val problem = when (result) {
                    SecretSave.SAVED -> null

                    SecretSave.NOT_SAVED -> context.getString(R.string.secret_not_saved)

                    SecretSave.ADDRESS_CHANGED -> context.getString(
                        R.string.secret_address_changed,
                        targetHost(entry.key, settings) ?: context.getString(R.string.not_set)
                    )
                }
                problem?.let { dialogs.message(entry.title, it) }
                refresh()
            }
            val retype = {
                val shownHost = targetHost(entry.key, settings)
                val note = shownHost?.let { context.getString(R.string.secret_goes_to, it) }
                dialogs.text(entry.title, "", secret = true, note = note) { typed ->
                    settle(credentials.saveSecret(entry.key, typed, shownHost, settings))
                }
            }
            if (!moved()) {
                retype()
            } else {
                val shownHost = targetHost(entry.key, settings)
                val reuse = context.getString(R.string.secret_reuse, shownHost)
                dialogs.pick(entry.title, listOf(context.getString(R.string.secret_retype), reuse), -1) {
                    if (it == 0) {
                        retype()
                    } else {
                        settle(credentials.confirmSecret(entry.key, shownHost, settings))
                    }
                }
            }
        }
    }

    private companion object {
        const val AUTO_COLOR = "auto"
        const val TYPED_KEYS = "raw"
        const val UNAVAILABLE_ALPHA = 0.38f
        val SEGMENTED = setOf(
            SettingKeys.AppearanceThemeMode.KEY,
            SettingKeys.AppearanceThemeSettings.KEY,
            SettingKeys.AppearanceCandidateWindowPreeditStyle.KEY,
            SettingKeys.AppearanceTsfPreeditStyle.KEY,
            SettingKeys.InputCharacterSet.KEY,
            SettingKeys.InputDefaultImeMode.KEY,
            SettingKeys.InputImeModeScope.KEY,
            SettingKeys.InputPunctuationLock.KEY
        )
    }
}
