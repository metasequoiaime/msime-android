/*
 * SPDX-License-Identifier: LGPL-2.1-or-later AND GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 * Settings sections adapted from fcitx5-android ui/main/settings/behavior/ *.
 */
package app.msime.android.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.BaseInputConnection
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import app.msime.android.R
import app.msime.android.home.ClipboardSwitch
import app.msime.android.home.HelpcodeTableChoice
import app.msime.android.home.HomeActivity
import app.msime.android.home.KeySoundChooser
import app.msime.android.home.SetupStatus
import app.msime.android.home.UpgradeNotices
import app.msime.android.home.VoiceCheckActivity
import app.msime.android.home.VoiceReadiness
import app.msime.android.home.openKeyboardList
import app.msime.android.home.pickKeyboard
import app.msime.android.settings.ui.AboutPage
import app.msime.android.settings.ui.ChordRules
import app.msime.android.settings.ui.ConsentPrompts
import app.msime.android.settings.ui.DesignKind
import app.msime.android.settings.ui.DesignPage
import app.msime.android.settings.ui.DesignPages
import app.msime.android.settings.ui.Dialogs
import app.msime.android.settings.ui.DocumentPage
import app.msime.android.settings.ui.ExternalEntries
import app.msime.android.settings.ui.ExternalEntry
import app.msime.android.settings.ui.GroupedRows
import app.msime.android.settings.ui.HardwareRows
import app.msime.android.settings.ui.PageRow
import app.msime.android.settings.ui.PageSummaries
import app.msime.android.settings.ui.Prerequisites
import app.msime.android.settings.ui.RestylingActivity
import app.msime.android.settings.ui.RowGroup
import app.msime.android.settings.ui.SearchItem
import app.msime.android.settings.ui.SettingRows
import app.msime.android.settings.ui.SettingSliders
import app.msime.android.settings.ui.SettingsPageModel
import app.msime.android.settings.ui.SettingsPreview
import app.msime.android.settings.ui.SettingsSearch
import app.msime.android.settings.ui.StoredSettings
import app.msime.android.settings.ui.StyleSection
import app.msime.android.settings.ui.TraditionalDisplay
import app.msime.android.settings.ui.WriteRule
import app.msime.android.theme.Design
import app.msime.android.theme.DesignRows
import app.msime.android.theme.DesignSegmented
import app.msime.android.theme.FontImport
import app.msime.android.theme.Fonts
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import app.msime.android.theme.designChip
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.DynamicColors
import java.io.IOException

class SettingsActivity : RestylingActivity() {
    private lateinit var content: LinearLayout
    private lateinit var display: TraditionalDisplay
    private lateinit var dialogs: Dialogs
    private lateinit var external: List<ExternalEntry>
    private var importing: SettingEntry? = null
    private var status: SetupStatus? = null
    private var rows: SettingRows? = null
    private var preview: SettingsPreview? = null
    private var keySounds: KeySoundChooser? = null
    private var searchAgain: (() -> Unit)? = null
    private var styleChoice: StyleSection? = null
    private var voice: VoiceReadiness? = null
    private var fab: View? = null
    private var searchClear: View? = null
    private var heroPlace: (() -> Unit)? = null
    private var heroCover: () -> Int = { 0 }
    private var design: DesignPage? = null
    private var upgrade: UpgradeNotices? = null
    private var shownSummaries: Map<String, String> = emptyMap()
    private val prerequisites by lazy { Prerequisites(this) }
    private val prompts by lazy { ConsentPrompts(this, decorate = display::apply) }

    private val fontPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val entry = importing
        if (uri == null || entry == null) return@registerForActivityResult
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()
        val outcome = try {
            contentResolver.openInputStream(uri)?.use { Fonts.library(this).import(name, it) }
        } catch (e: IOException) {
            null
        }
        when (outcome) {
            is FontImport.Added -> {
                SettingsStore(this).setString(entry.storage, outcome.choice)
                recreate()
            }

            FontImport.TooLarge -> dialogs.message(entry.title, getString(R.string.font_too_large))

            FontImport.Unreadable, null -> dialogs.message(entry.title, getString(R.string.font_unreadable))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        savedInstanceState?.getString(STATE_IMPORTING)?.let { key ->
            importing = SettingCatalog.entries.firstOrNull { it.key == key }
        }
        setContentView(R.layout.activity_settings)
        window.statusBarColor = Design.colors(this).bg
        window.navigationBarColor = Design.colors(this).bg
        content = findViewById(R.id.settings_content)
        val document = intent.getStringExtra(EXTRA_DOCUMENT)
        val page = SettingPage.values().firstOrNull { it.name == intent.getStringExtra(EXTRA_PAGE) }
        val chosen = DesignPages.of(intent.getStringExtra(EXTRA_DESIGN_PAGE))
        design = chosen
        val homeIntent = document == null && page == null && chosen == null
        val side = Ui.dp(this, Design.PAGE_INSET_DP)
        content.setPadding(side, 0, side, Ui.dp(this, if (homeIntent) 112f else 44f))
        findViewById<ScrollView>(R.id.settings_scroll).isVerticalScrollBarEnabled = false
        display = TraditionalDisplay(this)
        dialogs = Dialogs(this, display)
        external = ExternalEntries.load(this)
        val toolbar: MaterialToolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationIcon(R.drawable.ic_design_arrow_back)
        toolbar.navigationContentDescription = display.text(getString(R.string.back))
        toolbar.setNavigationOnClickListener { finish() }
        val title = when {
            document != null -> getString(DocumentPage.title(document))
            page != null -> titleOf(page)
            chosen != null -> getString(chosen.titleRes)
            else -> getString(R.string.settings_title)
        }
        toolbar.title = display.text(title)
        when {
            document != null -> DocumentPage.build(this, content, document)
            page != null -> buildPage(page)
            chosen != null -> buildDesign(chosen)
            else -> buildCategories()
        }
        if (homeIntent) {
            toolbar.visibility = View.GONE
            installFab()
            content.requestApplyInsets()
        }
        watchToolbar(toolbar, document != null, page != null || chosen != null)
        display.apply(content)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_VOICE_DOWNLOAD, false)) voice?.offerDownload()
        if (page == SettingPage.APPEARANCE || chosen?.id == "appearance") showPreview()
        if (display.enabled) ScriptDisplay.prepare { if (!isDestroyed) recreate() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_IMPORTING, importing?.key)
    }

    override fun onResume() {
        super.onResume()
        prompts.refresh()
        status?.refresh()
        upgrade?.refresh()
        rows?.refresh()
        voice?.render()
        preview?.show(emptyMap())
        keySounds?.refresh()
        searchAgain?.invoke()
    }

    override fun onPause() {
        upgrade?.stop()
        super.onPause()
    }

    override fun onStop() {
        styleChoice?.leave()
        super.onStop()
    }

    override fun onDestroy() {
        styleChoice?.close()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            status?.refresh()
            voice?.render()
        }
    }

    private fun titleTextView(toolbar: MaterialToolbar): TextView? {
        fun scan(view: View): TextView? {
            if (view is TextView && view.text == toolbar.title) return view
            if (view is ViewGroup) {
                for (index in 0 until view.childCount) scan(view.getChildAt(index))?.let { return it }
            }
            return null
        }
        return scan(toolbar)
    }

    private fun watchToolbar(toolbar: MaterialToolbar, document: Boolean, page: Boolean) {
        if (document) return
        val titleView = titleTextView(toolbar)
        val scroll = findViewById<ScrollView>(R.id.settings_scroll)
        val bar = Ui.dp(this, 44f)
        fun paint() {
            val scrolled = page && scroll.scrollY > bar
            val colors = Design.colors(this)
            toolbar.setBackgroundColor(if (scrolled) colors.surfaceContainerHigh else colors.bg)
            titleView?.let {
                it.alpha = if (scrolled) 1f else 0f
                it.translationY = if (scrolled) 0f else Ui.dp(this, 8f).toFloat()
            }
        }
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            paint()
            heroPlace?.invoke()
        }
        paint()
    }

    private fun showPreview() {
        findViewById<View>(R.id.settings_preview).apply {
            visibility = View.VISIBLE
            setOnClickListener { startActivity(Intent(this@SettingsActivity, HomeActivity::class.java)) }
        }
        preview = keyboardPreview().also {
            it.reserve(SettingSliders.tallestPreview(it::automaticHeightPercent))
            it.show(emptyMap())
        }
        heroPlace?.invoke()
    }

    private fun keyboardPreview() = findViewById<View>(R.id.settings_preview) as SettingsPreview

    private fun titleOf(page: SettingPage): String = resources.getStringArray(R.array.setting_pages)[page.ordinal]

    private fun openPage(page: SettingPage, anchor: String? = null) {
        val intent = Intent(this, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page.name)
        if (anchor != null) intent.putExtra(EXTRA_ANCHOR, anchor)
        startActivity(intent)
    }

    private fun card(): LinearLayout {
        val card = Ui.card(this)
        content.addView(card)
        return card.getChildAt(0) as LinearLayout
    }

    private fun buildCategories() {
        content.addView(brand())
        val slot = LinearLayout(this)
        slot.orientation = LinearLayout.VERTICAL
        content.addView(slot)
        val setup = SetupStatus(this, slot) {
            display.apply(it)
            upgrade?.spaceFromGroups()
        }
        status = setup
        setup.refresh()
        val notices = UpgradeNotices(this, setup, display::apply)
        upgrade = notices
        content.addView(notices.top)
        prompts.addRows(content, gapBelow = Ui.dp(this, Design.SECTION_TOP_DP))
        val field = EditText(this)
        field.id = R.id.settings_search
        field.hint = display.text(getString(R.string.search_settings))
        field.isSingleLine = true
        val search = FrameLayout(this)
        search.setBackgroundColor(Design.colors(this).bg)
        search.translationZ = Ui.dp(this, 1f).toFloat()
        search.outlineProvider = null
        search.addView(searchBar(field))
        content.addView(search)
        val scroll = findViewById<ScrollView>(R.id.settings_scroll)
        fun pinSearch() {
            search.translationY = (scroll.scrollY - search.top).coerceAtLeast(0).toFloat()
        }
        search.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> pinSearch() }
        heroPlace = ::pinSearch
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        content.addView(list)
        content.addView(notices.bottom)
        showCategories(list)
        fun fill() {
            list.removeAllViews()
            val typed = field.text.toString()
            val query = if (finds(typed)) typed else withoutComposing(field.text)
            val blank = query.isBlank()
            if (blank) showCategories(list) else showResults(list, query)
            notices.bottom.visibility = if (blank) View.VISIBLE else View.GONE
            searchClear?.visibility = if (field.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            fab?.visibility = if (field.text.isNullOrEmpty()) View.VISIBLE else View.GONE
            display.apply(list)
        }
        searchAgain = { if (field.text.isNotBlank() || summaries() != shownSummaries) fill() }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(text: Editable?) = fill()
        })
    }

    private fun brand(): View {
        val colors = Design.colors(this)
        val frame = FrameLayout(this)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            Ui.dp(this, Design.BRAND_HEIGHT_DP)
        )
        params.marginStart = -Ui.dp(this, Design.PAGE_INSET_DP)
        params.marginEnd = -Ui.dp(this, Design.PAGE_INSET_DP)
        frame.layoutParams = params
        frame.clipChildren = true
        val art = ImageView(this)
        art.setImageResource(R.drawable.ic_design_frond)
        art.setColorFilter(colors.primary, android.graphics.PorterDuff.Mode.SRC_IN)
        art.imageAlpha = 51
        art.rotation = -20f
        art.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        val artParams = FrameLayout.LayoutParams(Ui.dp(this, 178f), Ui.dp(this, 113f), Gravity.TOP or Gravity.END)
        artParams.topMargin = Ui.dp(this, 9f)
        art.layoutParams = artParams
        art.translationX = Ui.dp(this, 26f).toFloat()
        frame.addView(art)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(
            Ui.dp(this, Design.BRAND_INSET_DP),
            0,
            Ui.dp(this, Design.BRAND_INSET_DP),
            0
        )
        frame.addView(
            row,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        )
        val logo = ImageView(this)
        logo.setImageResource(R.drawable.ic_design_logo)
        val logoHeight = Ui.dp(this, Design.BRAND_LOGO_DP)
        val logoWidth = Math.round(logoHeight * 896f / 1266f)
        val logoParams = LinearLayout.LayoutParams(logoWidth, logoHeight)
        logoParams.marginEnd = Ui.dp(this, 14f)
        row.addView(logo, logoParams)
        val title = TextView(this)
        title.text = getString(R.string.product_name)
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, Design.BRAND_TEXT_SP)
        title.typeface = Ui.medium(this)
        title.setTextColor(colors.onSurface)
        title.letterSpacing = 0.01f
        title.includeFontPadding = false
        row.addView(title)
        return frame
    }

    private fun searchBar(field: EditText): View {
        val colors = Design.colors(this)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.minimumHeight = Ui.dp(this, Design.SEARCH_HEIGHT_DP)
        val idle = Design.rounded(this, colors.surfaceContainerHigh, Design.SEARCH_RADIUS_DP)
        val focused = Design.stroked(this, colors.surfaceContainerHigh, Design.SEARCH_RADIUS_DP, 2f, colors.primary)
        row.background = idle
        field.setOnFocusChangeListener { _, active -> row.background = if (active) focused else idle }
        row.setPadding(
            Ui.dp(this, 18f),
            0,
            Ui.dp(this, 5f),
            0
        )
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            Ui.dp(this, Design.SEARCH_HEIGHT_DP)
        )
        params.bottomMargin = Ui.dp(this, 8f)
        row.layoutParams = params
        val search = ImageView(this)
        search.setImageResource(R.drawable.ic_design_search)
        search.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        search.setOnClickListener {
            field.requestFocus()
            getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(field, 0)
        }
        search.setColorFilter(colors.onSurfaceVariant)
        val iconSize = Ui.dp(this, 22f)
        val iconParams = LinearLayout.LayoutParams(iconSize, iconSize)
        iconParams.marginEnd = Ui.dp(this, 12f)
        row.addView(search, iconParams)
        field.background = null
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
        field.typeface = Ui.regular(this)
        field.setTextColor(colors.onSurface)
        field.setHintTextColor(colors.onSurfaceVariant)
        field.setPadding(0, 0, 0, 0)
        field.includeFontPadding = false
        row.addView(
            field,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        )
        val clear = ImageView(this)
        clear.setImageResource(R.drawable.ic_close)
        clear.setColorFilter(colors.onSurfaceVariant)
        clear.scaleType = ImageView.ScaleType.CENTER_INSIDE
        clear.setPadding(Ui.dp(this, 10f), Ui.dp(this, 10f), Ui.dp(this, 10f), Ui.dp(this, 10f))
        val touch = Ui.dp(this, 44f)
        val clearParams = LinearLayout.LayoutParams(touch, touch)
        val ripple = TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)) {
            clear.setBackgroundResource(ripple.resourceId)
        }
        clear.contentDescription = display.text(getString(R.string.search_clear))
        clear.visibility = View.GONE
        clear.setOnClickListener { field.setText("") }
        row.addView(clear, clearParams)
        searchClear = clear
        return row
    }

    private fun installFab() {
        val root = findViewById<ViewGroup>(R.id.settings_root) ?: return
        val colors = Design.colors(this)
        val button = LinearLayout(this)
        button.orientation = LinearLayout.HORIZONTAL
        button.gravity = Gravity.CENTER_VERTICAL
        button.setPadding(Ui.dp(this, 17f), 0, Ui.dp(this, 20f), 0)
        val shape = Design.rounded(this, colors.primaryContainer, 18f)
        button.background = Design.ripple(
            this,
            ColorUtils.setAlphaComponent(colors.onPrimaryContainer, 0x1C),
            18f,
            shape
        )
        button.elevation = Ui.dp(this, 6f).toFloat()
        val icon = ImageView(this)
        icon.setImageResource(R.drawable.ic_design_keyboard)
        icon.setColorFilter(colors.onPrimaryContainer)
        val iconSize = Ui.dp(this, 24f)
        button.addView(icon, LinearLayout.LayoutParams(iconSize, iconSize))
        val label = TextView(this)
        label.text = getString(R.string.home_try_button)
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        label.typeface = Ui.medium(this)
        label.setTextColor(colors.onPrimaryContainer)
        label.includeFontPadding = false
        val labelParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        labelParams.marginStart = Ui.dp(this, 10f)
        button.addView(label, labelParams)
        val params = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Ui.dp(this, Design.FAB_HEIGHT_DP),
            Gravity.BOTTOM or Gravity.END
        )
        params.bottomMargin = Ui.dp(this, 34f)
        params.marginEnd = Ui.dp(this, 20f)
        button.layoutParams = params
        button.isClickable = true
        button.isFocusable = true
        button.contentDescription = label.text
        button.setOnClickListener { startActivity(Intent(this, HomeActivity::class.java)) }
        root.addView(button)
        fab = button
    }

    private fun openDesign(page: DesignPage, anchor: String? = null) {
        if (page.kind == DesignKind.OPEN) {
            val entry = external.firstOrNull { it.item.anchor == page.target } ?: return
            startActivity(Intent().setComponent(entry.component))
            return
        }
        val intent = Intent(this, SettingsActivity::class.java).putExtra(EXTRA_DESIGN_PAGE, page.id)
        if (anchor != null) intent.putExtra(EXTRA_ANCHOR, anchor)
        startActivity(intent)
    }

    private fun summaries(): Map<String, String> {
        val summaries = PageSummaries(this)
        return DesignPages.all.associate { it.id to summaries.of(it) }
    }

    private fun showCategories(list: LinearLayout) {
        val summaries = summaries()
        shownSummaries = summaries
        for ((caption, pages) in DesignPages.groups()) {
            list.addView(Ui.sectionHeader(this, getString(caption)))
            val card = Ui.card(this)
            val inner = card.getChildAt(0) as LinearLayout
            for (page in pages) {
                inner.addView(
                    Ui.navRow(
                        this,
                        page.iconRes,
                        getString(page.titleRes),
                        summaries.getValue(page.id),
                        null
                    ) { openDesign(page) }
                )
            }
            list.addView(card)
        }
    }

    private fun matches(query: String): List<SearchItem> {
        val items = SettingsSearch.settings(LocalizedCatalog.entries(this)) + external.map { it.item }
        return SettingsSearch.search(query, items) { pageText(it, display.enabled) }
    }

    private fun finds(query: String): Boolean = query.isNotBlank() && matches(query).isNotEmpty()

    private fun withoutComposing(text: Editable): String {
        val start = BaseInputConnection.getComposingSpanStart(text)
        val end = BaseInputConnection.getComposingSpanEnd(text)
        return if (start in 0 until end) text.removeRange(start, end).toString() else text.toString()
    }

    private fun pageForItem(item: SearchItem, externalByAnchor: Map<String, ExternalEntry>): DesignPage? =
        if (item.anchor in externalByAnchor) {
            DesignPages.pageOfExternal(item.anchor)
        } else {
            DesignPages.pageOfKey(item.anchor)
        }

    private fun showResults(list: LinearLayout, query: String) {
        val found = matches(query)
        if (found.isEmpty()) {
            list.addView(emptyResults())
            return
        }
        val externalByAnchor = external.associateBy { it.item.anchor }
        val grouped = LinkedHashMap<DesignPage, MutableList<SearchItem>>()
        for (item in found) {
            val page = pageForItem(item, externalByAnchor) ?: continue
            grouped.getOrPut(page) { mutableListOf() }.add(item)
        }
        var first = true
        for ((page, items) in grouped) {
            val header = DesignRows.hitHeader(this, page.iconRes, getString(page.titleRes)) { openDesign(page) }
            val card = Ui.card(this)
            if (!first) {
                card.layoutParams = (card.layoutParams as LinearLayout.LayoutParams).apply {
                    topMargin = Ui.dp(this@SettingsActivity, 12f)
                }
            }
            first = false
            val inner = card.getChildAt(0) as LinearLayout
            inner.addView(header)
            for (item in items) inner.addView(resultRow(item, externalByAnchor))
            list.addView(card)
        }
    }

    private fun emptyResults(): View {
        val colors = Design.colors(this)
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.setPadding(0, Ui.dp(this, 40f), 0, Ui.dp(this, 40f))
        val frond = ImageView(this)
        frond.setImageResource(R.drawable.ic_design_frond)
        frond.setColorFilter(colors.primary)
        frond.imageAlpha = 115
        val frondWidth = Ui.dp(this, 110f)
        val frondHeight = Math.round(frondWidth * 190f / 300f)
        column.addView(frond, LinearLayout.LayoutParams(frondWidth, frondHeight))
        val text = TextView(this)
        text.text = getString(R.string.nothing_found)
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        text.typeface = Ui.regular(this)
        text.setTextColor(colors.onSurfaceVariant)
        val params = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        params.topMargin = Ui.dp(this, 12f)
        column.addView(text, params)
        return column
    }

    private fun resultRow(item: SearchItem, externalByAnchor: Map<String, ExternalEntry>): View {
        val outside = externalByAnchor[item.anchor]
        if (outside != null) {
            return DesignRows.hitRow(this, item.title, item.summary.takeIf { it.isNotEmpty() }, null) {
                startActivity(Intent().setComponent(outside.component))
            }
        }
        val state = prerequisites.of(item.anchor)?.takeIf { it.stopped }
        val place = DesignPages.pageOfKey(item.anchor)?.let { getString(it.titleRes) }.orEmpty()
        val row = DesignRows.hitRow(this, item.title, state?.message, null) {
            val target = DesignPages.pageOfKey(item.anchor)
            if (target != null) openDesign(target, item.anchor) else openPage(item.page, item.anchor)
        }
        if (state != null) {
            row.contentDescription =
                display.text(getString(R.string.setting_unavailable, "${item.title} $place", state.message))
        }
        return row
    }

    private fun buildDesign(design: DesignPage) {
        val anchor = intent.getStringExtra(EXTRA_ANCHOR)
        val collapsing = mutableListOf<() -> Unit>()
        val about = AboutPage(this) { startActivity(documentIntent(it)) }
        val titleHolder = LinearLayout(this)
        titleHolder.orientation = LinearLayout.VERTICAL
        titleHolder.addView(Ui.bigTitle(this, getString(design.titleRes)))
        content.addView(titleHolder)
        var target: View? = null
        when (design.kind) {
            DesignKind.HELP -> {
                about.helpSection(card())
                content.addView(Ui.sectionHeader(this, getString(R.string.design_section_help_basic)))
                val navs = card()
                for (id in listOf("input", "helpcode", "ai", "translation")) {
                    val item = DesignPages.of(id) ?: continue
                    navs.addView(
                        Ui.navRow(
                            this,
                            item.iconRes,
                            getString(item.titleRes),
                            getString(item.summaryRes),
                            null
                        ) { openDesign(item) }
                    )
                }
            }

            DesignKind.FEEDBACK -> about.feedbackSection(card())

            DesignKind.ABOUT -> {
                content.addView(about.hero())
                val update = external.firstOrNull { it.item.anchor == DesignPages.UPDATE_EXTRA }
                if (update != null) {
                    val outer = Ui.card(this)
                    content.addView(outer)
                    val inner = outer.getChildAt(0) as LinearLayout
                    val row = externalRow(inner, update)
                    (outer.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 8f)
                    if (anchor == update.item.anchor) target = row
                }
                val infoOuter = Ui.card(this)
                content.addView(infoOuter)
                val info = infoOuter.getChildAt(0) as LinearLayout
                about.aboutSection(info)
                (infoOuter.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 8f)
            }

            else -> target = when (design.id) {
                "input" -> renderInputDesign(anchor, collapsing)
                "typo" -> renderTypoDesign(anchor, collapsing)
                "fuzzy" -> renderFuzzyDesign(anchor, collapsing)
                else -> renderDesignSections(design, titleHolder, anchor, collapsing)
            }
        }
        collapsing.forEach { it() }
        target?.let(::highlight)
    }

    private fun externalRow(card: LinearLayout, entry: ExternalEntry): View {
        val row = Ui.row(this, 0, entry.item.title, entry.item.summary.takeIf { it.isNotEmpty() }, Ui.chevron(this)) {
            startActivity(Intent().setComponent(entry.component))
        }
        card.addView(row)
        return row
    }

    private fun renderDesignSections(
        design: DesignPage,
        titleHolder: LinearLayout,
        anchor: String?,
        collapsing: MutableList<() -> Unit>
    ): View? {
        if (design.id == "appearance") hero(titleHolder)
        val rows = createRows(collapsing, anchor, design)
        if (design.id == "voice") voice = voiceReadiness()
        prompts.addRows(content, granted = { voice?.render() })
        val entries = LocalizedCatalog.entries(this).associateBy { it.key }
        val extras = external.associateBy { it.item.anchor }
        var target: View? = null
        var leading = true
        if (design.id == "appearance") {
            styleSection(rows, collapsing)
            leading = false
        }
        for (section in design.sections) {
            val sectionEntries = section.keys.mapNotNull { entries[it] }
            val title = when {
                section.titleRes == 0 -> ""
                section.titleRes != null -> getString(section.titleRes)
                else -> sectionEntries.firstOrNull()?.section.orEmpty()
            }
            val header = if (title.isNotEmpty()) {
                Ui.sectionHeader(this, title).also {
                    if (leading) {
                        (it.layoutParams as LinearLayout.LayoutParams).topMargin =
                            Ui.dp(this, Design.SECTION_FIRST_TOP_DP)
                    }
                    content.addView(it)
                }
            } else {
                null
            }
            leading = false
            val outer = Ui.card(this)
            content.addView(outer)
            val card = outer.getChildAt(0) as LinearLayout
            if (section.titleRes == R.string.design_section_default_ime) {
                card.addView(
                    Ui.row(this, 0, getString(R.string.design_action_default_ime), null, null) { pickKeyboard() }
                )
                card.addView(
                    Ui.row(this, 0, getString(R.string.design_action_system_settings), null, null) {
                        openKeyboardList()
                    }
                )
            }
            val placed = mutableMapOf<RowGroup, View>()
            for (entry in sectionEntries) {
                helpcodeUse(entry.key)?.let { addHelpcodeScheme(card, it, rows, entry) }
                val group = section.groupOf(entry.key)
                val view = if (group == null) {
                    rows.add(card, entry)
                } else {
                    placed.getOrPut(group) { GroupedRows(this, display, rows, entries).add(card, group) }
                }
                if (entry.key == SettingKeys.VoiceInputVoiceInput.KEY) voice?.let { card.addView(it.view) }
                if (entry.key == SettingKeys.AndroidSoundMode.KEY) addKeySounds(card)
                if (entry.key == anchor) target = view
            }
            for (extraAnchor in section.extras) {
                val entry = extras[extraAnchor] ?: continue
                val view = externalRow(card, entry)
                if (extraAnchor == VoiceCheckActivity::class.java.name && extraAnchor != anchor) {
                    collapsing.add { view.visibility = if (voice?.offersCheck == false) View.GONE else View.VISIBLE }
                }
                if (extraAnchor == anchor) target = view
            }
            collapsing.add {
                val shown = (0 until card.childCount).any { card.getChildAt(it).visibility == View.VISIBLE }
                if (header != null) header.visibility = if (shown) View.VISIBLE else View.GONE
                outer.visibility = if (shown) View.VISIBLE else View.GONE
            }
        }
        voice?.let { collapsing.add(0, it::render) }
        return target
    }

    private fun styleSection(rows: SettingRows, collapsing: MutableList<() -> Unit>) {
        val header = Ui.sectionHeader(this, getString(R.string.keyboard_style_section))
        (header.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, Design.SECTION_FIRST_TOP_DP)
        content.addView(header)
        val outer = Ui.card(this)
        content.addView(outer)
        styleChoice?.close()
        val choice = StyleSection(
            this,
            KeyboardStyles(SettingsStore(this)),
            findViewById(R.id.settings_root),
            display::text
        ) {
            rows.refresh()
            preview?.show(emptyMap())
            display.apply(content)
        }
        styleChoice = choice
        (outer.getChildAt(0) as LinearLayout).addView(choice.view)
        collapsing.add(choice::show)
        choice.show()
    }

    private fun helpcodeUse(key: String): HelpcodeUse? = when (key) {
        SettingKeys.HelpcodeShowSpHelpcodeInCandidateWindow.KEY -> HelpcodeUse.SHUANGPIN
        SettingKeys.HelpcodeShowQpHelpcodeInCandidateWindow.KEY -> HelpcodeUse.QUANPIN
        else -> null
    }

    private fun addHelpcodeScheme(card: LinearLayout, use: HelpcodeUse, rows: SettingRows, shownWith: SettingEntry) {
        val tables = HelpcodeTableChoice(this)
        val title = getString(R.string.helpcode_row_scheme)
        val holder = LinearLayout(this)
        holder.orientation = LinearLayout.VERTICAL
        var value: TextView? = null
        val show = { value?.text = display.text(tables.label(use)) }
        value = Ui.valueRow(holder, this, title, tables.label(use)) {
            dialogs.pick(title, tables.all().map { it.second }, tables.current(use)) {
                tables.use(use, it)
                show()
            }
        }
        card.addView(holder)
        rows.follow(holder, emptyList()) {
            holder.visibility = if (rows.absent(shownWith)) View.GONE else View.VISIBLE
            show()
        }
    }

    private fun createRows(collapsing: MutableList<() -> Unit>, anchor: String?, design: DesignPage?): SettingRows {
        val created = SettingRows(
            this,
            display,
            rules(),
            ::importFont,
            ::changed,
            replacements = replacements(),
            notes = mapOf(SettingKeys.AndroidThemeSeed.KEY to ::seedReach),
            prompts = prompts,
            prerequisites = prerequisites,
            revealed = anchor,
            neighbours = design?.sections.orEmpty().flatMapTo(mutableSetOf()) { it.keys },
            refreshed = { collapsing.forEach { it() } },
            preview = { preview?.show(it) },
            automaticHeight = { keyboardPreview().automaticHeightPercent() },
            tryOut = { key, from -> keyboardPreview().tryOut(key, from) }
        )
        rows = created
        return created
    }

    private fun addDesignSection(
        titleRes: Int?,
        collapsing: MutableList<() -> Unit>,
        visible: () -> Boolean,
        fill: (LinearLayout) -> Unit
    ): LinearLayout {
        val header = titleRes?.let {
            Ui.sectionHeader(this, getString(it)).also { view -> content.addView(view) }
        }
        val outer = Ui.card(this)
        content.addView(outer)
        val inner = outer.getChildAt(0) as LinearLayout
        fill(inner)
        collapsing.add {
            val shown = visible()
            header?.visibility = if (shown) View.VISIBLE else View.GONE
            outer.visibility = if (shown) View.VISIBLE else View.GONE
        }
        return inner
    }

    private fun pageNavRow(title: String, value: TextView, onClick: () -> Unit): View {
        val trailing = LinearLayout(this)
        trailing.orientation = LinearLayout.HORIZONTAL
        trailing.gravity = Gravity.CENTER_VERTICAL
        trailing.addView(value)
        trailing.addView(Ui.chevron(this))
        return Ui.row(this, 0, title, null, trailing) { onClick() }
    }

    private fun renderInputDesign(anchor: String?, collapsing: MutableList<() -> Unit>): View? {
        val entries = LocalizedCatalog.entries(this).associateBy { it.key }
        val rows = createRows(collapsing, anchor, design)
        fun stored(key: String): Any = StoredSettings.read(SettingsStore(this).raw(), entries.getValue(key))
        fun choice(key: String): SettingControl.Choice = entries.getValue(key).control as SettingControl.Choice
        fun japanese(): Boolean = stored(SettingKeys.InputMode.KEY) == true
        fun sought(vararg keys: String): Boolean = anchor in keys
        fun schemaIndex(): Int = choice(SettingKeys.InputSchema.KEY).values.indexOf(stored(SettingKeys.InputSchema.KEY))
            .coerceAtLeast(0)
        var target: View? = null
        fun addSetting(card: LinearLayout, key: String): View {
            val view = rows.add(card, entries.getValue(key))
            if (key == anchor) target = view
            return view
        }
        fun addGroup(card: LinearLayout, group: RowGroup) {
            val view = GroupedRows(this, display, rows, entries).add(card, group)
            if (anchor in group.keys) target = view
        }

        fun addExternal(card: LinearLayout, targetName: String) {
            val entry = external.firstOrNull { it.item.anchor == targetName } ?: return
            val view = externalRow(card, entry)
            if (targetName == anchor) target = view
        }

        val colors = Design.colors(this)
        val side = Ui.dp(this, Design.ROW_INSET_DP)
        val topOuter = Ui.card(this)
        content.addView(topOuter)
        val top = topOuter.getChildAt(0) as LinearLayout

        val modeEntry = entries.getValue(SettingKeys.InputMode.KEY)
        val modeControl = choice(SettingKeys.InputMode.KEY)
        fun modeIndex(): Int = modeControl.values.indexOf(stored(SettingKeys.InputMode.KEY)).coerceAtLeast(0)
        val language = LinearLayout(this)
        language.orientation = LinearLayout.VERTICAL
        language.setPadding(side, Ui.dp(this, 14f), side, Ui.dp(this, 14f))
        val languageTitle = TextView(this)
        languageTitle.text = getString(R.string.design_scheme_language)
        languageTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, Design.ROW_TITLE_SP)
        languageTitle.typeface = Ui.regular(this)
        languageTitle.setTextColor(colors.onSurface)
        languageTitle.includeFontPadding = false
        DesignRows.lineHeight(languageTitle, Design.ROW_TITLE_SP, 1.4f)
        language.addView(languageTitle)
        val languageSeg = DesignSegmented(this)
        val languageParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        languageParams.topMargin = Ui.dp(this, 10f)
        language.addView(languageSeg, languageParams)
        languageSeg.show(modeControl.labels, modeIndex()) { which ->
            rows.change(modeEntry, modeControl.values[which])
        }
        top.addView(language)

        val schemes = LinearLayout(this)
        schemes.orientation = LinearLayout.VERTICAL
        schemes.setPadding(side, Ui.dp(this, 14f), side, Ui.dp(this, 16f))
        val schemesTitle = TextView(this)
        schemesTitle.text = getString(R.string.design_schemes_title)
        schemesTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, Design.ROW_TITLE_SP)
        schemesTitle.typeface = Ui.regular(this)
        schemesTitle.setTextColor(colors.onSurface)
        schemesTitle.includeFontPadding = false
        DesignRows.lineHeight(schemesTitle, Design.ROW_TITLE_SP, 1.4f)
        schemes.addView(schemesTitle)
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        val gridParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        gridParams.topMargin = Ui.dp(this, 12f)
        schemes.addView(grid, gridParams)
        val chipGroup = ChipGroup(this)
        chipGroup.chipSpacingHorizontal = Ui.dp(this, 8f)
        chipGroup.chipSpacingVertical = Ui.dp(this, 8f)
        val chipParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        chipParams.topMargin = Ui.dp(this, 12f)
        schemes.addView(chipGroup, chipParams)
        top.addView(schemes)

        val schemaEntry = entries.getValue(SettingKeys.InputSchema.KEY)
        val schemaControl = choice(SettingKeys.InputSchema.KEY)
        val samples = resources.getStringArray(R.array.design_scheme_samples)
        fun fillSchemes() {
            grid.removeAllViews()
            var row: LinearLayout? = null
            val count = schemaControl.labels.size
            for (index in 0 until count) {
                if (index % 3 == 0) {
                    row = LinearLayout(this)
                    row.orientation = LinearLayout.HORIZONTAL
                    val params = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                    if (index > 0) params.topMargin = Ui.dp(this, 8f)
                    grid.addView(row, params)
                }
                val selected = index == schemaIndex()
                val cell = LinearLayout(this)
                cell.orientation = LinearLayout.VERTICAL
                cell.gravity = Gravity.CENTER
                cell.setPadding(Ui.dp(this, 4f), Ui.dp(this, 10f), Ui.dp(this, 4f), Ui.dp(this, 10f))
                cell.isClickable = true
                cell.isFocusable = true
                val shape = if (selected) {
                    Design.rounded(this, colors.primaryContainer, 14f)
                } else {
                    Design.stroked(this, android.graphics.Color.TRANSPARENT, 14f, 1f, colors.outlineVariant)
                }
                cell.background = Design.ripple(this, DesignRows.pressedTint(this), 14f, shape)
                val title = TextView(this)
                title.text = schemaControl.labels[index]
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                title.typeface = Ui.medium(this)
                title.setTextColor(if (selected) colors.onPrimaryContainer else colors.onSurface)
                title.includeFontPadding = false
                title.gravity = Gravity.CENTER_HORIZONTAL
                DesignRows.lineHeight(title, 15f, 1.4f)
                cell.addView(title)
                val sample = TextView(this)
                sample.text = samples.getOrNull(index).orEmpty()
                sample.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                sample.typeface = Ui.regular(this)
                sample.setTextColor(
                    if (selected) {
                        ColorUtils.setAlphaComponent(colors.onPrimaryContainer, 204)
                    } else {
                        colors.onSurfaceVariant
                    }
                )
                sample.includeFontPadding = false
                sample.gravity = Gravity.CENTER_HORIZONTAL
                DesignRows.lineHeight(sample, 12f, 1.45f)
                val sampleParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
                sampleParams.topMargin = Ui.dp(this, 1f)
                cell.addView(sample, sampleParams)
                cell.setOnClickListener { rows.change(schemaEntry, schemaControl.values[index]) }
                val params = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                )
                if (index % 3 < 2) params.marginEnd = Ui.dp(this, 8f)
                row?.addView(cell, params)
            }
            val last = grid.getChildAt(grid.childCount - 1) as? LinearLayout ?: return
            while (last.childCount < 3) {
                val spacer = View(this)
                val params = LinearLayout.LayoutParams(0, 1, 1f)
                if (last.childCount < 2) params.marginEnd = Ui.dp(this, 8f)
                last.addView(spacer, params)
            }
        }
        fun fillChips() {
            chipGroup.removeAllViews()
            val shown = if (sought(SettingKeys.InputShuangpinSchema.KEY)) 1 else schemaIndex()
            val key = when (shown) {
                1 -> SettingKeys.InputShuangpinSchema.KEY
                0 -> SettingKeys.AndroidKeyboardType.KEY
                else -> return
            }
            val targetEntry = entries.getValue(key)
            val control = choice(key)
            val custom = if (shown == 1) customLayoutName() else null
            val current = if (custom == null) stored(key) else null
            for (index in control.values.indices) {
                var chipRef: Chip? = null
                val chip = designChip(this, control.labels[index], control.values[index] == current) { checked ->
                    if (checked) {
                        rows.change(targetEntry, control.values[index])
                    } else {
                        chipRef?.isChecked = true
                    }
                }
                chipRef = chip
                chipGroup.addView(chip)
            }
            if (custom != null) {
                var chipRef: Chip? = null
                val chip = designChip(this, custom, true) { checked -> if (!checked) chipRef?.isChecked = true }
                chipRef = chip
                chipGroup.addView(chip)
            }
        }
        var lastSchemeSignature: String? = null
        fun refreshSchemes() {
            val signature = "${japanese()}|${schemaIndex()}|${stored(SettingKeys.InputShuangpinSchema.KEY)}|" +
                "${stored(SettingKeys.AndroidKeyboardType.KEY)}|${customLayoutName()}"
            if (signature == lastSchemeSignature) return
            lastSchemeSignature = signature
            val asked = sought(SettingKeys.InputSchema.KEY, SettingKeys.InputShuangpinSchema.KEY)
            schemes.visibility = if (japanese() && !asked) View.GONE else View.VISIBLE
            fillSchemes()
            fillChips()
        }
        collapsing.add(0) {
            languageSeg.select(modeIndex())
            refreshSchemes()
        }

        external.firstOrNull { it.item.anchor == DesignPages.SHUANGPIN_LAYOUTS }?.let { entry ->
            val layouts = externalRow(top, entry)
            if (entry.item.anchor == anchor) target = layouts
            collapsing.add {
                val usable = !japanese() && schemaIndex() == 1
                layouts.visibility = if (usable || sought(entry.item.anchor)) View.VISIBLE else View.GONE
            }
        }

        val wubiKeys = arrayOf(
            SettingKeys.InputWubiSchema.KEY,
            SettingKeys.InputWubiMixedPinyin.KEY,
            SettingKeys.InputWubiCodeHint.KEY,
            SettingKeys.InputWubiZMode.KEY,
            SettingKeys.InputWubiFourCodeAutoCommit.KEY,
            SettingKeys.InputWubiFifthCodeTopCommit.KEY,
            SettingKeys.FrequencyAdjustmentWubiMode.KEY
        )
        val wubiTables = "app.msime.android.home.WubiTablesActivity"
        val wubiCard = addDesignSection(
            R.string.design_section_wubi,
            collapsing,
            { (!japanese() && schemaIndex() == 2) || sought(*wubiKeys, wubiTables) }
        ) { card ->
            for (key in wubiKeys) addSetting(card, key)
            addExternal(card, wubiTables)
        }
        wubiCard.tag = "wubi"

        val typoPage = DesignPages.of("typo")
        val fuzzyPage = DesignPages.of("fuzzy")
        val typoPages = listOf(
            SettingKeys.QuanpinAutocorrectTransposition.KEY,
            SettingKeys.QuanpinAutocorrectNeighbor.KEY,
            SettingKeys.QuanpinAutocorrectDeletion.KEY,
            SettingKeys.QuanpinAutocorrectInsertion.KEY
        )
        fun countOn(keys: List<String>): Int = keys.count { stored(it) == true }
        fun summary(count: Int, format: Int): String =
            if (count > 0) getString(format, count) else getString(R.string.design_off)
        var typoValue: TextView? = null
        var fuzzyValue: TextView? = null
        addDesignSection(
            R.string.design_section_pinyin,
            collapsing,
            { !japanese() }
        ) { card ->
            if (typoPage != null) {
                val value = TextView(this)
                typoValue = value
                card.addView(pageNavRow(getString(typoPage.titleRes), value) { openDesign(typoPage) })
            }
            if (fuzzyPage != null) {
                val value = TextView(this)
                fuzzyValue = value
                card.addView(pageNavRow(getString(fuzzyPage.titleRes), value) { openDesign(fuzzyPage) })
            }
        }
        collapsing.add {
            typoValue?.let { it.text = summary(countOn(typoPages), R.string.design_count_items) }
            val rules = stored(SettingKeys.AndroidFuzzyRules.KEY) as Int
            fuzzyValue?.text = summary(Integer.bitCount(rules), R.string.design_count_groups)
        }

        addDesignSection(R.string.design_section_frequency, collapsing, { true }) { card ->
            for (key in listOf(
                SettingKeys.FrequencyAdjustmentMode.KEY,
                SettingKeys.FrequencyAdjustmentTriggerCount.KEY,
                SettingKeys.FrequencyAdjustmentLinearStep.KEY,
                SettingKeys.AndroidLearning.KEY
            )) {
                addSetting(card, key)
            }
        }

        addDesignSection(R.string.design_section_candidates, collapsing, { true }) { card ->
            addSetting(card, SettingKeys.InputDiscardSpellingOnBlur.KEY)
            addSetting(card, SettingKeys.InputEnterLearnsEnglishWord.KEY)
            addSetting(card, SettingKeys.AndroidJianpin.KEY)
        }

        addDesignSection(R.string.design_section_space_punct, collapsing, { true }) { card ->
            for (key in listOf(
                SettingKeys.InputChineseAsciiSpacing.KEY,
                SettingKeys.InputChineseAsciiSpacingWithinWord.KEY,
                SettingKeys.InputPunctuationLock.KEY,
                SettingKeys.InputPairedPunctuation.KEY,
                SettingKeys.AndroidChinesePunctuation.KEY,
                SettingKeys.AndroidFullWidth.KEY
            )) {
                addSetting(card, key)
            }
            addGroup(card, HardwareRows.marks)
        }

        addDesignSection(R.string.design_section_smart_punctuation, collapsing, { true }) { card ->
            for (key in listOf(
                SettingKeys.InputSmartPunctuation.KEY,
                SettingKeys.InputSmartPunctuationSpaceConvert.KEY,
                SettingKeys.InputSmartPunctuationRepeatToChinese.KEY,
                SettingKeys.InputSmartPunctuationDirectDigit.KEY,
                SettingKeys.InputSmartPunctuationDirectLetter.KEY
            )) {
                addSetting(card, key)
            }
        }

        addDesignSection(R.string.design_section_default_state, collapsing, { true }) { card ->
            for (key in listOf(
                SettingKeys.InputDefaultImeMode.KEY,
                SettingKeys.InputImeModeScope.KEY,
                SettingKeys.InputCharacterSet.KEY
            )) {
                addSetting(card, key)
            }
        }

        val japaneseKeys = arrayOf(
            SettingKeys.InputJapaneseSchema.KEY,
            SettingKeys.InputJapaneseEditByKana.KEY,
            SettingKeys.InputJapaneseCandidateStyle.KEY,
            SettingKeys.InputJapaneseInlineStyle.KEY,
            SettingKeys.InputJapaneseDictionaryHinted.KEY,
            SettingKeys.FrequencyAdjustmentJapaneseMode.KEY
        )
        val japaneseDictionary = "app.msime.android.home.JapaneseDictionaryEntry"
        addDesignSection(
            R.string.design_section_japanese,
            collapsing,
            { japanese() || sought(*japaneseKeys, japaneseDictionary) }
        ) { card ->
            for (key in japaneseKeys) addSetting(card, key)
            addExternal(card, japaneseDictionary)
        }

        if (anchor == SettingKeys.InputSchema.KEY || anchor == SettingKeys.InputShuangpinSchema.KEY) {
            target = schemes
        }
        if (anchor == SettingKeys.InputMode.KEY) target = language
        return target
    }

    private fun renderTypoDesign(anchor: String?, collapsing: MutableList<() -> Unit>): View? {
        val entries = LocalizedCatalog.entries(this).associateBy { it.key }
        val rows = createRows(collapsing, anchor, design)
        val colors = Design.colors(this)
        val side = Ui.dp(this, Design.ROW_INSET_DP)
        var target: View? = null
        val keys = listOf(
            SettingKeys.QuanpinAutocorrectTransposition.KEY to R.string.design_typo_swap,
            SettingKeys.QuanpinAutocorrectNeighbor.KEY to R.string.design_typo_neighbor,
            SettingKeys.QuanpinAutocorrectDeletion.KEY to R.string.design_typo_deletion,
            SettingKeys.QuanpinAutocorrectInsertion.KEY to R.string.design_typo_insertion
        )
        val firstOuter = Ui.card(this)
        content.addView(firstOuter)
        val first = firstOuter.getChildAt(0) as LinearLayout
        val chips = ChipGroup(this)
        chips.chipSpacingHorizontal = Ui.dp(this, 8f)
        chips.chipSpacingVertical = Ui.dp(this, 8f)
        chips.setPadding(side, Ui.dp(this, 14f), side, Ui.dp(this, 14f))
        first.addView(chips)
        fun fillChips() {
            chips.removeAllViews()
            for ((key, labelRes) in keys) {
                val entry = entries.getValue(key)
                val checked = StoredSettings.read(SettingsStore(this).raw(), entry) == true
                val chip = designChip(this, getString(labelRes), checked) { now ->
                    rows.change(entry, now)
                }
                chips.addView(chip)
            }
        }
        collapsing.add(::fillChips)
        val secondOuter = Ui.card(this)
        content.addView(secondOuter)
        (secondOuter.layoutParams as LinearLayout.LayoutParams).topMargin = Ui.dp(this, 14f)
        val second = secondOuter.getChildAt(0) as LinearLayout
        val markerEntry = entries.getValue(SettingKeys.QuanpinAutocorrectMarker.KEY)
        val markerRow = rows.add(second, markerEntry)
        if (SettingKeys.QuanpinAutocorrectMarker.KEY == anchor) target = markerRow
        if (keys.any { it.first == anchor }) target = firstOuter
        firstOuter.contentDescription = getString(R.string.design_page_typo)
        return target
    }

    private fun renderFuzzyDesign(anchor: String?, collapsing: MutableList<() -> Unit>): View? {
        val entries = LocalizedCatalog.entries(this).associateBy { it.key }
        val rows = createRows(collapsing, anchor, design)
        val entry = entries.getValue(SettingKeys.AndroidFuzzyRules.KEY)
        val control = entry.control as SettingControl.Flags
        val side = Ui.dp(this, Design.ROW_INSET_DP)
        var target: View? = null
        val topOuter = Ui.card(this)
        content.addView(topOuter)
        val top = topOuter.getChildAt(0) as LinearLayout
        val switch = Ui.switchView(this)
        val switchListener = CompoundButton.OnCheckedChangeListener { _, on ->
            val store = SettingsStore(this)
            if (on) {
                val remembered = store.read(SettingKeys.AndroidFuzzyRulesRemembered)
                rows.change(entry, if (remembered != 0) remembered else DEFAULT_FUZZY_RULES)
            } else {
                store.setInt(
                    SettingKeys.AndroidFuzzyRulesRemembered.STORAGE,
                    StoredSettings.read(store.raw(), entry) as Int
                )
                rows.change(entry, 0)
            }
        }
        switch.isChecked = (StoredSettings.read(SettingsStore(this).raw(), entry) as Int) != 0
        switch.setOnCheckedChangeListener(switchListener)
        val switchRow = Ui.row(this, 0, getString(R.string.design_page_fuzzy), null, switch, null)
        switchRow.setOnClickListener { switch.toggle() }
        top.addView(switchRow)
        fun switchBits(): Int = StoredSettings.read(SettingsStore(this).raw(), entry) as Int
        collapsing.add {
            val on = switchBits() != 0
            if (switch.isChecked != on) {
                switch.setOnCheckedChangeListener(null)
                switch.isChecked = on
                switch.setOnCheckedChangeListener(switchListener)
            }
        }
        val initialCount = 6
        val groups = listOf(
            R.string.design_fuzzy_initial to (0 until initialCount),
            R.string.design_fuzzy_final to (initialCount until control.labels.size)
        )
        for ((titleRes, indices) in groups) {
            content.addView(Ui.sectionHeader(this, getString(titleRes)))
            val outer = Ui.card(this)
            content.addView(outer)
            val inner = outer.getChildAt(0) as LinearLayout
            val chips = ChipGroup(this)
            chips.chipSpacingHorizontal = Ui.dp(this, 8f)
            chips.chipSpacingVertical = Ui.dp(this, 8f)
            chips.setPadding(side, Ui.dp(this, 14f), side, Ui.dp(this, 14f))
            inner.addView(chips)
            fun bits(): Int = StoredSettings.read(SettingsStore(this).raw(), entry) as Int
            fun fill() {
                chips.removeAllViews()
                val current = bits()
                for (index in indices) {
                    val bit = 1 shl index
                    val chip = designChip(
                        this,
                        control.labels[index],
                        current and bit != 0
                    ) { checked ->
                        val before = bits()
                        val after = if (checked) before or bit else before and bit.inv()
                        rows.change(entry, after)
                    }
                    chips.addView(chip)
                }
            }
            collapsing.add(::fill)
            if (SettingKeys.AndroidFuzzyRules.KEY == anchor) target = outer
        }
        return target
    }

    private fun buildPage(page: SettingPage) {
        val anchor = intent.getStringExtra(EXTRA_ANCHOR)
        val collapsing = mutableListOf<() -> Unit>()
        val about = AboutPage(this) { startActivity(documentIntent(it)) }
        val titleHolder = LinearLayout(this)
        titleHolder.orientation = LinearLayout.VERTICAL
        titleHolder.addView(Ui.bigTitle(this, titleOf(page)))
        content.addView(titleHolder)
        if (page == SettingPage.ABOUT) content.addView(about.hero())
        if (page == SettingPage.APPEARANCE) hero(titleHolder)
        val rows = createRows(collapsing, anchor, design)
        if (page == SettingPage.VOICE) voice = voiceReadiness()
        val sections = SettingsPageModel.sections(page, external, LocalizedCatalog.entries(this))
        prompts.addRows(content, granted = { voice?.render() })
        var target: View? = null
        var leading = true
        fun add(title: String, extra: (LinearLayout) -> Unit = {}) {
            val header = Ui.sectionHeader(this, title)
            if (leading) {
                (header.layoutParams as LinearLayout.LayoutParams).topMargin =
                    Ui.dp(this, Design.SECTION_FIRST_TOP_DP)
                leading = false
            }
            content.addView(header)
            val card = card()
            extra(card)
            for (row in sections.firstOrNull { it.title == title }?.rows.orEmpty()) {
                val (view, key) = when (row) {
                    is PageRow.Setting -> rows.add(card, row.entry) to row.entry.key
                    is PageRow.External -> addExternal(card, row.entry) to row.entry.item.anchor
                }
                if (key == SettingKeys.VoiceInputVoiceInput.KEY) voice?.let { card.addView(it.view) }
                if (key == VoiceCheckActivity::class.java.name && key != anchor) {
                    collapsing.add {
                        view.visibility = if (voice?.offersCheck == false) View.GONE else View.VISIBLE
                    }
                }
                if (key == anchor) target = view
                if (key == SettingKeys.AndroidSoundMode.KEY) addKeySounds(card)
            }
            collapsing.add {
                val shown = (0 until card.childCount).any { card.getChildAt(it).visibility == View.VISIBLE }
                header.visibility = if (shown) View.VISIBLE else View.GONE
                (card.parent as View).visibility = header.visibility
            }
        }
        val fixed = if (page == SettingPage.ABOUT) {
            listOf(
                getString(R.string.section_help) to about::helpSection,
                getString(R.string.section_feedback) to about::feedbackSection,
                getString(R.string.section_about) to about::aboutSection
            )
        } else {
            emptyList()
        }
        for ((title, extra) in fixed) add(title, extra)
        for (section in sections) if (fixed.none { it.first == section.title }) add(section.title)
        voice?.let { collapsing.add(0, it::render) }
        collapsing.forEach { it() }
        target?.let(::highlight)
    }

    private fun hero(titleHolder: View) {
        val body = findViewById<ViewGroup>(R.id.settings_body)
        val preview = findViewById<View>(R.id.settings_preview)
        val colors = Design.colors(this)
        val topOffset = Ui.dp(this, 2f)
        val bottomPad = Ui.dp(this, 14f)
        val bottomGap = Ui.dp(this, 8f)
        val backdrop = View(this)
        backdrop.setBackgroundColor(colors.bg)
        backdrop.visibility = View.GONE
        val index = body.indexOfChild(preview)
        body.addView(backdrop, index, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, 0, Gravity.TOP))
        val spacer = View(this)
        content.addView(
            spacer,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0)
        )
        val scroll = findViewById<ScrollView>(R.id.settings_scroll)
        fun updateSpacer() {
            val height = preview.height + topOffset + bottomPad + bottomGap
            if (spacer.layoutParams.height != height) {
                spacer.layoutParams.height = height
                spacer.requestLayout()
            }
            val backdropHeight = preview.height + topOffset + bottomPad
            if (backdrop.layoutParams.height != backdropHeight) {
                backdrop.layoutParams.height = backdropHeight
                backdrop.requestLayout()
            }
        }
        fun place() {
            if (preview.visibility != View.VISIBLE || preview.height == 0) {
                backdrop.visibility = View.GONE
                return
            }
            backdrop.visibility = View.VISIBLE
            val offset = (titleHolder.bottom.toFloat() - scroll.scrollY).coerceAtLeast(0f)
            preview.translationY = offset + topOffset
            backdrop.translationY = offset
            val bgParams = backdrop.layoutParams
            val height = preview.height + topOffset + bottomPad
            if (bgParams.height != height) {
                bgParams.height = height
                backdrop.requestLayout()
            }
        }
        heroCover = { spacer.layoutParams.height }
        heroPlace = {
            updateSpacer()
            place()
        }
        preview.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            updateSpacer()
            place()
        }
        content.post {
            updateSpacer()
            place()
        }
    }

    private fun voiceReadiness(): VoiceReadiness {
        val switch = LocalizedCatalog.entries(this).first { it.key == SettingKeys.VoiceInputVoiceInput.KEY }
        return VoiceReadiness(this, display, prompts, switch.notice)
    }

    private fun addKeySounds(card: LinearLayout) {
        val chooser = KeySoundChooser(this)
        card.addView(chooser.view)
        chooser.refresh()
        keySounds = chooser
    }

    private fun addExternal(card: LinearLayout, entry: ExternalEntry): View {
        val item = entry.item
        val row = Ui.row(this, 0, item.title, item.summary, Ui.chevron(this)) {
            startActivity(Intent().setComponent(entry.component))
        }
        card.addView(row)
        return row
    }

    private fun highlight(view: View) {
        val colour = Ui.attrColor(this, com.google.android.material.R.attr.colorSecondaryContainer)
        val background = view.background
        view.setBackgroundColor(colour)
        view.postDelayed({ view.background = background }, HIGHLIGHT_MILLIS)
        val scroll = content.parent as ScrollView
        view.post {
            val offset = android.graphics.Rect()
            view.getDrawingRect(offset)
            scroll.offsetDescendantRectToMyCoords(view, offset)
            scroll.smoothScrollTo(0, offset.top - heroCover())
        }
    }

    private fun documentIntent(document: String): Intent =
        Intent(this, SettingsActivity::class.java).putExtra(EXTRA_DOCUMENT, document)

    private fun rules(): Map<String, WriteRule> = ChordRules.rules(this, dialogs) + mapOf(
        SettingKeys.VoiceInputVoiceInput.KEY to WriteRule { value, _, apply ->
            if (value == true) voice?.turnedOn()
            apply()
        },
        SettingKeys.UtilityClipboardHistory.KEY to WriteRule { value, revert, apply ->
            val clipboard = ClipboardSwitch(this)
            val lost = if (value == true) 0 else clipboard.entriesLostByDisabling()
            val accept = {
                clipboard.set(value == true)
                apply()
            }
            if (lost == 0) {
                accept()
            } else {
                dialogs.confirm(
                    getString(R.string.clipboard_off_title),
                    getString(R.string.clipboard_off_message, lost),
                    accept,
                    revert
                )
            }
        },
        SettingKeys.InputShuangpinSchema.KEY to WriteRule { _, _, apply ->
            CustomSchemeChoice(SettingsStore(this)).clearCustomLayout()
            apply()
        },
        SettingKeys.AndroidThemeSeed.KEY to WriteRule { _, _, apply ->
            ThemeManager.setAuto(this, false)
            apply()
        }
    )

    private fun seedReach(): String? =
        getString(R.string.seed_keyboard_only).takeUnless { DynamicColors.isDynamicColorAvailable() }

    private fun replacements(): Map<String, () -> String?> =
        mapOf(SettingKeys.InputShuangpinSchema.KEY to ::customLayoutName)

    private fun customLayoutName(): String? {
        val name = CustomSchemeChoice(SettingsStore(this)).customLayout() ?: return null
        return getString(R.string.custom_layout_in_use, name)
    }

    private fun importFont(entry: SettingEntry) {
        importing = entry
        fontPicker.launch(arrayOf("*/*"))
    }

    private fun changed(entry: SettingEntry) {
        keySounds?.refresh()
        if (entry.key in REDRAWN) recreate() else preview?.show(emptyMap())
    }

    companion object {
        fun open(context: Context, key: String): Intent = Intent(context, SettingsActivity::class.java)
            .putExtra(EXTRA_DESIGN_PAGE, DesignPages.pageOfKey(key)?.id)
            .putExtra(EXTRA_ANCHOR, key)

        const val EXTRA_PAGE = "page"
        const val EXTRA_ANCHOR = "anchor"
        const val EXTRA_DESIGN_PAGE = "design_page"
        const val EXTRA_DOCUMENT = "document"
        const val EXTRA_VOICE_DOWNLOAD = "voice_download"
        private const val STATE_IMPORTING = "importing"
        private const val HIGHLIGHT_MILLIS = 1500L
        private const val DEFAULT_FUZZY_RULES = (1 shl 0) or (1 shl 2) or (1 shl 8)
        private const val UNAVAILABLE_ALPHA = 0.38f
        private val REDRAWN = setOf(
            SettingKeys.AndroidThemeAuto.KEY,
            SettingKeys.AndroidThemeSeed.KEY,
            SettingKeys.AppearanceThemeMode.KEY,
            SettingKeys.AppearanceThemeSettings.KEY,
            SettingKeys.AppearanceSettingsTraditional.KEY
        )
    }
}
