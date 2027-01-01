/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.content.Context
import android.content.Intent
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.home.SkinsActivity
import app.msime.android.home.toolStates
import app.msime.android.panels.ToolStates
import app.msime.android.panels.ToolbarTool
import app.msime.android.settings.BooleanSetting
import app.msime.android.settings.PunctuationLock
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.ToolbarSettings
import app.msime.android.settings.read

private const val ACTION_AI_ACCOUNT = "app.msime.android.action.AI_ACCOUNT"

class ChromeTools(
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine,
    private val host: KeyboardChrome.Host,
    private val swipe: ChromeSwipeSymbols,
    private val oneHanded: ChromeOneHanded,
    private val adjust: () -> Unit,
    private val onBar: (ToolbarTool) -> Boolean
) {
    private var context: Context? = null

    fun attach(context: Context) {
        this.context = context
    }

    fun shortcut(action: String) {
        val tool = when (action) {
            "trad" -> ToolbarTool.TRAD
            "punct" -> ToolbarTool.PUNCT
            "width" -> ToolbarTool.WIDTH
            else -> return
        }
        val before = states()
        use(tool)
        val after = states()
        if (after != before && !onBar(tool)) announce(tool, after)
    }

    private fun states() = ToolbarSettings(settings).toolStates()

    private fun announce(tool: ToolbarTool, states: ToolStates) = when (tool) {
        ToolbarTool.TRAD -> notice(if (states.traditional) R.string.chrome_traditional else R.string.chrome_simplified)

        ToolbarTool.WIDTH ->
            notice(if (states.fullWidth) R.string.chrome_full_width_on else R.string.chrome_half_width_on)

        ToolbarTool.PUNCT -> notice(
            if (states.chinesePunctuation) {
                R.string.chrome_chinese_punctuation
            } else {
                R.string.chrome_english_punctuation
            }
        )

        else -> Unit
    }

    fun use(tool: ToolbarTool) {
        when (tool) {
            ToolbarTool.SETTINGS -> host.openSettings()

            ToolbarTool.SKIN -> context?.startScreen(SkinsActivity::class.java)

            ToolbarTool.TRANSLATE -> host.openTranslation()

            ToolbarTool.DICTIONARY -> host.openDictionary()

            ToolbarTool.AI -> openAiAccount()

            ToolbarTool.CLIPBOARD -> host.openClipboard()

            ToolbarTool.EMOJI -> host.openEmoji()

            ToolbarTool.SYMBOLS -> host.openSymbols()

            ToolbarTool.PHRASES -> host.openPhrases()

            ToolbarTool.HIDE -> host.hideKeyboard()

            ToolbarTool.MENU -> host.openMenu()

            ToolbarTool.MIC -> Unit

            ToolbarTool.ONE_HANDED -> oneHanded.toggle()

            ToolbarTool.KEYBOARD -> host.openKeyboardSwitcher()

            ToolbarTool.RESIZE -> adjust()

            ToolbarTool.TRAD -> {
                val on = flip(SettingKeys.InputCharacterSet)
                engine().writeTraditional(on)
                host.refresh()
            }

            ToolbarTool.PUNCT -> togglePunctuation()

            ToolbarTool.WIDTH -> {
                val on = flip(SettingKeys.AndroidFullWidth)
                engine().writeFullWidth(on)
                swipe.refresh()
            }
        }
    }

    private fun togglePunctuation() {
        if (PunctuationLock.of(settings) != PunctuationLock.FOLLOW) {
            notice(R.string.punctuation_locked)
            return
        }
        val on = flip(SettingKeys.AndroidChinesePunctuation)
        engine().writeChinesePunctuation(on)
        swipe.refresh()
    }

    private fun flip(setting: BooleanSetting): Boolean {
        val on = !settings.read(setting)
        settings.setBool(setting.storage, on)
        return on
    }

    private fun openAiAccount() {
        val context = context ?: return
        context.startActivity(
            Intent(ACTION_AI_ACCOUNT).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun notice(id: Int) {
        val context = context ?: return
        context.toast(context.getString(id))
    }
}
