/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 * Settings sections adapted from fcitx5-android ui/main/settings/behavior/ *.
 */
package app.msime.android.settings

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.msime.android.R
import app.msime.android.dictionary.DictionaryActivity
import app.msime.android.home.StatisticsActivity
import app.msime.android.home.ClipboardSwitch
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class SettingsActivity : AppCompatActivity() {
    private lateinit var settings: SettingsStore
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyToActivity(this)
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        setContentView(R.layout.activity_settings)
        val toolbar: MaterialToolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        toolbar.setNavigationOnClickListener { finish() }
        content = findViewById(R.id.settings_content)
        buildUi()
    }

    private fun buildUi() {
        content.addView(Ui.sectionHeader(this, "键盘布局"))
        val layoutCard = Ui.card(this)
        val layoutGroup = toggleGroup()
        for (i in KEYBOARD_NAMES.indices) addToggle(layoutGroup, KEYBOARD_NAMES[i], i)
        layoutGroup.check(indexOf(KEYBOARD_VALUES, settings.keyboardType()))
        layoutGroup.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (isChecked) {
                val index = group.indexOfChild(group.findViewById(checkedId))
                if (index >= 0) settings.setKeyboardType(KEYBOARD_VALUES[index])
            }
        }
        (layoutCard.getChildAt(0) as LinearLayout).addView(layoutGroup)
        content.addView(layoutCard)

        content.addView(Ui.sectionHeader(this, "输入方案（26 键）"))
        val schemeCard = Ui.card(this)
        val schemeInner = schemeCard.getChildAt(0) as LinearLayout
        val schemeGroup = toggleGroup()
        for (i in SCHEME_NAMES.indices) addToggle(schemeGroup, SCHEME_NAMES[i], i)
        schemeGroup.check(minOf(settings.chineseScheme(), SCHEME_NAMES.size - 1))
        schemeGroup.addOnButtonCheckedListener { group, checkedId, isChecked ->
            if (isChecked) {
                val index = group.indexOfChild(group.findViewById(checkedId))
                if (index >= 0) settings.setChineseScheme(index)
            }
        }
        schemeInner.addView(schemeGroup)
        val groupParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        groupParams.topMargin = Ui.dp(this, 2f)
        groupParams.bottomMargin = Ui.dp(this, 6f)
        schemeGroup.layoutParams = groupParams

        lateinit var shuangpinValue: TextView
        shuangpinValue = Ui.valueRow(
            schemeInner,
            this,
            "双拼方案",
            SHUANGPIN_NAMES[minOf(settings.shuangpinScheme(), SHUANGPIN_NAMES.size - 1)]
        ) {
            pick("双拼方案", SHUANGPIN_NAMES, settings.shuangpinScheme()) { which ->
                settings.setShuangpinScheme(which)
                shuangpinValue.text = SHUANGPIN_NAMES[which]
            }
        }

        val wubiIndex = minOf(
            settings.getInt(SettingKeys.InputWubiSchema.STORAGE, SettingKeys.InputWubiSchema.DEFAULT),
            WUBI_NAMES.size - 1
        )
        lateinit var wubiValue: TextView
        wubiValue = Ui.valueRow(schemeInner, this, "五笔版本", WUBI_NAMES[wubiIndex]) {
            pick(
                "五笔版本",
                WUBI_NAMES,
                settings.getInt(SettingKeys.InputWubiSchema.STORAGE, SettingKeys.InputWubiSchema.DEFAULT)
            ) { which ->
                settings.setInt(SettingKeys.InputWubiSchema.STORAGE, which)
                wubiValue.text = WUBI_NAMES[which]
            }
        }

        val helpIndex =
            minOf(
                settings.getInt(SettingKeys.AndroidHelpcodeScheme.STORAGE, SettingKeys.AndroidHelpcodeScheme.DEFAULT),
                HELPCODE_NAMES.size - 1
            )
        lateinit var helpcodeValue: TextView
        helpcodeValue = Ui.valueRow(schemeInner, this, "辅助码", HELPCODE_NAMES[helpIndex]) {
            pick(
                "辅助码方案",
                HELPCODE_NAMES,
                settings.getInt(SettingKeys.AndroidHelpcodeScheme.STORAGE, SettingKeys.AndroidHelpcodeScheme.DEFAULT)
            ) { which ->
                settings.setInt(SettingKeys.AndroidHelpcodeScheme.STORAGE, which)
                helpcodeValue.text = HELPCODE_NAMES[which]
            }
        }
        content.addView(schemeCard)

        content.addView(Ui.sectionHeader(this, "主题"))
        val themeCard = Ui.card(this)
        val themeInner = themeCard.getChildAt(0) as LinearLayout
        themeInner.addView(
            Ui.switchRow(this, "跟随系统取色", "根据系统壁纸动态取色（Material You）", ThemeManager.isAuto(this)) { checked ->
                ThemeManager.setAuto(this, checked)
                recreate()
            }
        )
        val swatches = LinearLayout(this)
        swatches.orientation = LinearLayout.HORIZONTAL
        swatches.setPadding(0, Ui.dp(this, 6f), 0, Ui.dp(this, 4f))
        val currentSeed = ThemeManager.manualSeed(this)
        val auto = ThemeManager.isAuto(this)
        for (i in ThemeManager.PRESET_COLORS.indices) {
            val color = ThemeManager.PRESET_COLORS[i]
            val holder = FrameLayout(this)
            val dot = View(this)
            val shape = GradientDrawable()
            shape.shape = GradientDrawable.OVAL
            shape.setColor(color)
            if (!auto && color == currentSeed) {
                shape.setStroke(
                    Ui.dp(this, 2f),
                    Ui.attrColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFF191D18.toInt())
                )
            }
            dot.background = shape
            val size = Ui.dp(this, 26f)
            val dotParams = FrameLayout.LayoutParams(size, size)
            dotParams.gravity = Gravity.CENTER
            holder.addView(dot, dotParams)
            val touch = Ui.dp(this, 40f)
            holder.layoutParams = LinearLayout.LayoutParams(touch, touch)
            holder.contentDescription = ThemeManager.PRESET_NAMES[i]
            holder.setOnClickListener {
                ThemeManager.setManualSeed(this, color)
                ThemeManager.setAuto(this, false)
                recreate()
            }
            swatches.addView(holder)
        }
        themeInner.addView(swatches)

        lateinit var keyboardThemeValue: TextView
        keyboardThemeValue = Ui.valueRow(
            themeInner,
            this,
            "键盘主题",
            ThemeManager.KEYBOARD_THEME_NAMES[ThemeManager.keyboardThemeIndex(this)]
        ) {
            pick("键盘主题", ThemeManager.KEYBOARD_THEME_NAMES, ThemeManager.keyboardThemeIndex(this)) { which ->
                ThemeManager.setKeyboardTheme(this, ThemeManager.KEYBOARD_THEME_IDS[which])
                keyboardThemeValue.text = ThemeManager.KEYBOARD_THEME_NAMES[which]
            }
        }
        themeInner.addView(
            Ui.switchRow(this, "按键边框", "为按键绘制边框 / 阴影（fcitx5 风格）", ThemeManager.keyBorder(this)) { checked ->
                ThemeManager.setKeyBorder(this, checked)
            }
        )
        themeInner.addView(
            Ui.switchRow(this, "描边样式", "使用描边而非阴影", ThemeManager.keyBorderStroke(this)) { checked ->
                ThemeManager.setKeyBorderStroke(this, checked)
            }
        )

        val radiusLabels = arrayOf("0 dp", "2 dp", "4 dp", "6 dp", "8 dp", "12 dp", "16 dp")
        val radiusValues = intArrayOf(0, 2, 4, 6, 8, 12, 16)
        lateinit var radiusValue: TextView
        radiusValue = Ui.valueRow(
            themeInner,
            this,
            "按键圆角",
            radiusLabels[indexOf(radiusValues, ThemeManager.keyRadiusDp(this))]
        ) {
            pick("按键圆角", radiusLabels, indexOf(radiusValues, ThemeManager.keyRadiusDp(this))) { which ->
                ThemeManager.setKeyRadiusDp(this, radiusValues[which])
                radiusValue.text = radiusLabels[which]
            }
        }

        val marginLabels = arrayOf("0 dp", "2 dp", "4 dp", "6 dp")
        val marginValues = intArrayOf(0, 2, 4, 6)
        lateinit var horizontalMarginValue: TextView
        horizontalMarginValue = Ui.valueRow(
            themeInner,
            this,
            "按键横向间距",
            marginLabels[indexOf(marginValues, ThemeManager.keyHMarginDp(this))]
        ) {
            pick("按键横向间距", marginLabels, indexOf(marginValues, ThemeManager.keyHMarginDp(this))) { which ->
                ThemeManager.setKeyHMarginDp(this, marginValues[which])
                horizontalMarginValue.text = marginLabels[which]
            }
        }
        lateinit var verticalMarginValue: TextView
        verticalMarginValue = Ui.valueRow(
            themeInner,
            this,
            "按键纵向间距",
            marginLabels[indexOf(marginValues, ThemeManager.keyVMarginDp(this))]
        ) {
            pick("按键纵向间距", marginLabels, indexOf(marginValues, ThemeManager.keyVMarginDp(this))) { which ->
                ThemeManager.setKeyVMarginDp(this, marginValues[which])
                verticalMarginValue.text = marginLabels[which]
            }
        }
        content.addView(themeCard)

        content.addView(Ui.sectionHeader(this, "键盘与交互"))
        val interactionCard = Ui.card(this)
        val interactionInner = interactionCard.getChildAt(0) as LinearLayout
        addSwitch(
            interactionInner,
            "按键气泡",
            "按下时在按键上方显示预览（fcitx5 风格）",
            SettingKeys.AndroidPopupOnKeyPress.STORAGE,
            true
        )
        val feedbackNames = arrayOf("跟随系统", "开启", "关闭")
        lateinit var hapticValue: TextView
        hapticValue = Ui.valueRow(
            interactionInner,
            this,
            "按键震动",
            feedbackNames[minOf(settings.hapticMode(), 2)]
        ) {
            pick("按键震动", feedbackNames, settings.hapticMode()) { which ->
                settings.setInt(SettingKeys.AndroidHapticMode.STORAGE, which)
                hapticValue.text = feedbackNames[which]
            }
        }
        lateinit var soundValue: TextView
        soundValue = Ui.valueRow(
            interactionInner,
            this,
            "按键音效",
            feedbackNames[minOf(settings.soundMode(), 2)]
        ) {
            pick("按键音效", feedbackNames, settings.soundMode()) { which ->
                settings.setInt(SettingKeys.AndroidSoundMode.STORAGE, which)
                soundValue.text = feedbackNames[which]
            }
        }
        val delayLabels = arrayOf("150 ms", "250 ms", "300 ms", "450 ms", "600 ms")
        val delayValues = intArrayOf(150, 250, 300, 450, 600)
        lateinit var delayValue: TextView
        delayValue = Ui.valueRow(
            interactionInner,
            this,
            "长按延迟",
            delayLabels[indexOf(delayValues, settings.longPressDelay())]
        ) {
            pick("长按延迟", delayLabels, indexOf(delayValues, settings.longPressDelay())) { which ->
                settings.setInt(SettingKeys.AndroidLongPressDelay.STORAGE, delayValues[which])
                delayValue.text = delayLabels[which]
            }
        }
        val swipeNames = arrayOf("关闭", "向下滑动", "向上滑动")
        lateinit var swipeValue: TextView
        swipeValue = Ui.valueRow(
            interactionInner,
            this,
            "字母键滑动符号",
            swipeNames[minOf(settings.swipeSymbolDirection(), 2)]
        ) {
            pick("字母键滑动符号", swipeNames, settings.swipeSymbolDirection()) { which ->
                settings.setInt(SettingKeys.AndroidSwipeSymbolDirection.STORAGE, which)
                swipeValue.text = swipeNames[which]
            }
        }
        addSwitch(
            interactionInner,
            "空格滑动移动光标",
            "组字时左右翻页，空闲时移动光标",
            SettingKeys.AndroidSpaceSwipeCursor.STORAGE,
            SettingKeys.AndroidSpaceSwipeCursor.DEFAULT
        )
        addSwitch(
            interactionInner,
            "大写锁定保持",
            "Shift 切换大写后保持，不自动复位",
            SettingKeys.AndroidKeepUppercase.STORAGE,
            SettingKeys.AndroidKeepUppercase.DEFAULT
        )
        val heightLabels = arrayOf("自动", "30%", "35%", "40%", "45%", "50%")
        val heightValues = intArrayOf(0, 30, 35, 40, 45, 50)
        lateinit var heightValue: TextView
        heightValue = Ui.valueRow(
            interactionInner,
            this,
            "键盘高度",
            heightLabels[indexOf(heightValues, ThemeManager.keyboardHeightPercent(this))]
        ) {
            pick("键盘高度", heightLabels, indexOf(heightValues, ThemeManager.keyboardHeightPercent(this))) { which ->
                ThemeManager.setKeyboardHeightPercent(this, heightValues[which])
                heightValue.text = heightLabels[which]
            }
        }
        val columnLabels = arrayOf("3 列", "4 列", "5 列", "6 列")
        val columnValues = intArrayOf(3, 4, 5, 6)
        lateinit var columnValue: TextView
        columnValue = Ui.valueRow(
            interactionInner,
            this,
            "展开候选列数",
            columnLabels[indexOf(columnValues, settings.expandedGridColumns())]
        ) {
            pick("展开候选列数", columnLabels, indexOf(columnValues, settings.expandedGridColumns())) { which ->
                settings.setInt(SettingKeys.AndroidExpandedGridColumns.STORAGE, columnValues[which])
                columnValue.text = columnLabels[which]
            }
        }
        content.addView(interactionCard)

        content.addView(Ui.sectionHeader(this, "模糊音"))
        val fuzzyCard = Ui.card(this)
        val chipGroup = ChipGroup(this)
        chipGroup.chipSpacingHorizontal = Ui.dp(this, 6f)
        chipGroup.chipSpacingVertical = Ui.dp(this, 2f)
        val rules = settings.fuzzyRules()
        for (i in FUZZY_NAMES.indices) {
            val bit = 1 shl i
            val chip = Chip(this)
            chip.text = FUZZY_NAMES[i]
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            chip.typeface = Ui.regular(this)
            chip.isCheckable = true
            chip.isChecked = (rules and bit) != 0
            chip.setOnCheckedChangeListener { _, isChecked ->
                val current = settings.fuzzyRules()
                settings.setFuzzyRules(if (isChecked) current or bit else current and bit.inv())
            }
            chipGroup.addView(chip)
        }
        (fuzzyCard.getChildAt(0) as LinearLayout).addView(chipGroup)
        content.addView(fuzzyCard)

        content.addView(Ui.sectionHeader(this, "输入选项"))
        val inputCard = Ui.card(this)
        val inputInner = inputCard.getChildAt(0) as LinearLayout
        addSwitch(
            inputInner,
            "简拼 / 混拼",
            "nh → 你好",
            SettingKeys.AndroidJianpin.STORAGE,
            SettingKeys.AndroidJianpin.DEFAULT
        )
        addSwitch(
            inputInner,
            "整句输入",
            null,
            SettingKeys.AssociationSentenceWordlattice.STORAGE,
            SettingKeys.AssociationSentenceWordlattice.DEFAULT
        )
        addSwitch(
            inputInner,
            "长词前缀补全",
            null,
            SettingKeys.AssociationPrefixCompletion.STORAGE,
            SettingKeys.AssociationPrefixCompletion.DEFAULT
        )
        addSwitch(
            inputInner,
            "英文候选混输",
            null,
            SettingKeys.GeneralCnEnMixedInput.STORAGE,
            SettingKeys.GeneralCnEnMixedInput.DEFAULT
        )
        addSwitch(
            inputInner,
            "九键英文",
            null,
            SettingKeys.AndroidNineKeyEnglish.STORAGE,
            SettingKeys.AndroidNineKeyEnglish.DEFAULT
        )
        addSwitch(
            inputInner,
            "V 模式计算",
            "v1+2*3 → 7",
            SettingKeys.UtilityVMode.STORAGE,
            SettingKeys.UtilityVMode.DEFAULT
        )
        addSwitch(
            inputInner,
            "选词调频与用户词库",
            null,
            SettingKeys.AndroidLearning.STORAGE,
            SettingKeys.AndroidLearning.DEFAULT
        )
        addSwitch(
            inputInner,
            "大写开头原样输入",
            null,
            SettingKeys.AndroidUppercaseLiteral.STORAGE,
            SettingKeys.AndroidUppercaseLiteral.DEFAULT
        )
        addSwitch(inputInner, "日语罗马音输入", null, SettingKeys.InputMode.STORAGE, SettingKeys.InputMode.DEFAULT)
        addSwitch(
            inputInner,
            "显示候选注释",
            "在候选下方显示来源 / 辅助码等注释",
            SettingKeys.AndroidShowCandidateComment.STORAGE,
            SettingKeys.AndroidShowCandidateComment.DEFAULT
        )
        content.addView(inputCard)

        content.addView(Ui.sectionHeader(this, "标点与转换"))
        val punctCard = Ui.card(this)
        val punctInner = punctCard.getChildAt(0) as LinearLayout
        addSwitch(
            punctInner,
            "中文标点",
            null,
            SettingKeys.AndroidChinesePunctuation.STORAGE,
            SettingKeys.AndroidChinesePunctuation.DEFAULT
        )
        addSwitch(punctInner, "全角字符", null, SettingKeys.AndroidFullWidth.STORAGE, SettingKeys.AndroidFullWidth.DEFAULT)
        addSwitch(
            punctInner,
            "繁体输出",
            null,
            SettingKeys.InputCharacterSet.STORAGE,
            SettingKeys.InputCharacterSet.DEFAULT
        )
        addSwitch(
            punctInner,
            "成对标点补全",
            null,
            SettingKeys.InputPairedPunctuation.STORAGE,
            SettingKeys.InputPairedPunctuation.DEFAULT
        )
        content.addView(punctCard)

        content.addView(Ui.sectionHeader(this, "候选混输"))
        val mixCard = Ui.card(this)
        val mixInner = mixCard.getChildAt(0) as LinearLayout
        addSwitch(
            mixInner,
            "Emoji",
            null,
            SettingKeys.GeneralEmojiMixedInput.STORAGE,
            SettingKeys.GeneralEmojiMixedInput.DEFAULT
        )
        addSwitch(
            mixInner,
            "颜文字",
            null,
            SettingKeys.GeneralKaomojiMixedInput.STORAGE,
            SettingKeys.GeneralKaomojiMixedInput.DEFAULT
        )
        addSwitch(
            mixInner,
            "日期时间",
            "rq / sj / xq",
            SettingKeys.UtilityDateTimeCandidates.STORAGE,
            SettingKeys.UtilityDateTimeCandidates.DEFAULT
        )
        addSwitch(
            mixInner,
            "快捷短语",
            null,
            SettingKeys.UtilityQuickPhraseCandidates.STORAGE,
            SettingKeys.UtilityQuickPhraseCandidates.DEFAULT
        )
        content.addView(mixCard)

        content.addView(Ui.sectionHeader(this, "剪贴板"))
        val clipCard = Ui.card(this)
        val clipInner = clipCard.getChildAt(0) as LinearLayout
        val clipSwitch = ClipboardSwitch(this)
        lateinit var recording: CompoundButton
        val recordingRow = Ui.switchRow(this, "记录剪贴板历史", null, settings.clipboardEnabled()) { checked ->
            val lost = if (checked) 0 else clipSwitch.entriesLostByDisabling()
            if (lost == 0) clipSwitch.set(checked) else confirmClearing(lost, clipSwitch, recording)
        }
        recording = switchIn(recordingRow)!!
        clipInner.addView(recordingRow)
        val clipLabels = arrayOf("50 条", "100 条", "200 条", "500 条", "1000 条")
        val clipValues = SettingKeys.AndroidClipboardLimit.ALLOWED.toIntArray()
        lateinit var clipValue: TextView
        clipValue = Ui.valueRow(
            clipInner,
            this,
            "历史容量",
            clipLabels[indexOf(clipValues, settings.clipboardLimit())]
        ) {
            pick("历史容量", clipLabels, indexOf(clipValues, settings.clipboardLimit())) { which ->
                settings.setInt(SettingKeys.AndroidClipboardLimit.STORAGE, clipValues[which])
                clipValue.text = clipLabels[which]
            }
        }
        content.addView(clipCard)

        content.addView(Ui.sectionHeader(this, "词库与快捷短语"))
        val dictCard = Ui.card(this)
        (dictCard.getChildAt(0) as LinearLayout).addView(
            Ui.row(this, R.drawable.ic_clipboard, "管理用户词库与快捷短语", null, Ui.chevron(this)) {
                startActivity(Intent(this, DictionaryActivity::class.java))
            }
        )
        content.addView(dictCard)

        content.addView(Ui.sectionHeader(this, "输入统计（仅本机）"))
        val statsCard = Ui.card(this)
        (statsCard.getChildAt(0) as LinearLayout).addView(
            Ui.row(this, R.drawable.ic_clipboard, getString(R.string.statistics_title), null, Ui.chevron(this)) {
                startActivity(Intent(this, StatisticsActivity::class.java))
            }
        )
        content.addView(statsCard)

        content.addView(Ui.sectionHeader(this, "关于"))
        val aboutCard = Ui.card(this)
        val about = TextView(this)
        about.text = "水杉输入法（msime-android）\nC++ 原生输入引擎 · Android 壳\n" +
            "全拼 / 双拼 / 九宫格 / 14键 / 18键 / 五笔 / 注音 / 辅助码 / 模糊音 / 整句 / 用户词库 / 剪贴板 / Emoji"
        about.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        about.typeface = Ui.regular(this)
        about.setLineSpacing(0f, 1.25f)
        about.setTextColor(
            Ui.attrColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF414942.toInt())
        )
        val aboutInner = aboutCard.getChildAt(0) as LinearLayout
        aboutInner.addView(about)
        val licenseButton = Ui.button(this, "开源许可与致谢", true)
        licenseButton.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle("开源许可与致谢")
                .setMessage(
                    "水杉输入法（msime-android）\n" +
                        "本软件以 LGPL-2.1-or-later 发布。\n\n" +
                        "界面与交互参考/改编自 fcitx5-android（LGPL-2.1-or-later，" +
                        "Copyright 2021-2026 Fcitx5 for Android Contributors），" +
                        "仅使用其 Android 壳层设计，核心输入算法为本项目自有 C++ 引擎。\n\n" +
                        "核心算法移植自自有项目 msime 与 MSIME-Windows；" +
                        "剪贴板历史策略移植自 msime。\n\n" +
                        "字体：Noto Sans SC（SIL OFL 1.1）；图标：Material Icons（Apache-2.0）。" +
                        "\n完整许可见仓库 LICENSE / NOTICE.md。"
                )
                .setPositiveButton("关闭", null)
                .show()
        }
        aboutInner.addView(licenseButton)
        content.addView(aboutCard)
    }

    private fun confirmClearing(count: Int, clipSwitch: ClipboardSwitch, recording: CompoundButton) {
        MaterialAlertDialogBuilder(this)
            .setTitle("关闭剪贴板记录")
            .setMessage("将清空已记录的 $count 条剪贴板历史，含置顶的内容。")
            .setPositiveButton("清空并关闭") { _, _ -> clipSwitch.set(false) }
            .setNegativeButton("取消") { dialog, _ -> dialog.cancel() }
            .setOnCancelListener { recording.isChecked = true }
            .show()
    }

    private fun switchIn(view: View): CompoundButton? {
        if (view is CompoundButton) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { switchIn(view.getChildAt(it)) }
    }

    private fun pick(title: String, items: Array<String>, current: Int, onPick: (Int) -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(items, current) { dialog, which ->
                onPick(which)
                dialog.dismiss()
            }
            .show()
    }

    private fun toggleGroup(): MaterialButtonToggleGroup {
        val group = MaterialButtonToggleGroup(this)
        group.isSingleSelection = true
        group.isSelectionRequired = true
        return group
    }

    private fun addToggle(group: MaterialButtonToggleGroup, label: String, id: Int) {
        val button = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle)
        button.id = id
        button.text = label
        button.isAllCaps = false
        button.typeface = Ui.regular(this)
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        button.minWidth = 0
        button.minHeight = Ui.dp(this, 40f)
        button.insetTop = Ui.dp(this, 2f)
        button.insetBottom = Ui.dp(this, 2f)
        button.setPadding(0, 0, 0, 0)
        group.addView(button, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }

    private fun addSwitch(parent: LinearLayout, title: String, subtitle: String?, key: String, def: Boolean) {
        parent.addView(
            Ui.switchRow(this, title, subtitle, settings.getBool(key, def)) { checked ->
                settings.setBool(key, checked)
            }
        )
    }

    private fun indexOf(values: IntArray, target: Int): Int = maxOf(0, values.indexOf(target))

    private companion object {
        val KEYBOARD_NAMES = arrayOf("26键", "九宫格", "14键", "18键")
        val KEYBOARD_VALUES = intArrayOf(
            SettingsStore.KEYBOARD_26,
            SettingsStore.KEYBOARD_9,
            SettingsStore.KEYBOARD_14,
            SettingsStore.KEYBOARD_18
        )
        val SCHEME_NAMES = arrayOf("全拼", "双拼", "五笔", "注音")
        val SHUANGPIN_NAMES = arrayOf(
            "小鹤双拼", "自然码双拼", "首道双拼", "微软双拼", "搜狗双拼",
            "紫光双拼", "智能ABC双拼", "国标双拼", "拼音加加双拼"
        )
        val WUBI_NAMES = arrayOf("五笔 86", "五笔 98", "新世纪五笔")
        val HELPCODE_NAMES = arrayOf("关闭", "自然码", "小鹤", "蓝天小雨点", "首右 2.0", "首右 Plus", "拼音加加")
        val FUZZY_NAMES = arrayOf(
            "z / zh", "c / ch", "s / sh", "n / l", "f / h", "r / l",
            "an / ang", "en / eng", "in / ing", "ian / iang", "uan / uang"
        )
    }
}
