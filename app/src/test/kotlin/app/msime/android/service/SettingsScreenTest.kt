/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.service

import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import app.msime.android.clipboard.ClipboardHistory
import app.msime.android.home.StatisticsActivity
import app.msime.android.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsScreenTest {
    private val screen by lazy { Robolectric.buildActivity(SettingsActivity::class.java).setup().get() }

    private fun descendants(view: View): Sequence<View> = sequence {
        yield(view)
        if (view is ViewGroup) for (i in 0 until view.childCount) yieldAll(descendants(view.getChildAt(i)))
    }

    private fun switchBeside(title: String): CompoundButton {
        val label = descendants(screen.findViewById(android.R.id.content))
            .first { it is TextView && it.text.toString() == title }
        return generateSequence(label.parent as View) { it.parent as View }
            .firstNotNullOf { row -> descendants(row).filterIsInstance<CompoundButton>().firstOrNull() }
    }

    private fun flip(title: String) {
        switchBeside(title).toggle()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun answer(button: Int) {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun history() = ClipboardHistory(application).entries()

    @Test
    fun switchesWriteThePublishedKeys() {
        flip("选词调频与用户词库")
        flip("繁体输出")
        assertFalse(settingsPreferences().getBoolean("opt_learning", true))
        assertTrue(settingsPreferences().getBoolean("opt_traditional", false))
    }

    @Test
    fun theStatisticsRowOpensThePageThatShowsAndClearsTheCounts() {
        val content = screen.findViewById<View>(android.R.id.content)
        val label = descendants(content).first { it is TextView && it.text.toString() == "输入统计" }
        generateSequence(label) { it.parent as? View }.first { it.hasOnClickListeners() }.performClick()

        assertEquals(StatisticsActivity::class.java.name, shadowOf(screen).nextStartedActivity.component?.className)
        assertTrue(descendants(content).none { it is TextView && it.text.toString() == "清空统计" })
    }

    @Test
    fun turningRecordingOffAsksBeforeClearing() {
        ClipboardHistory(application).add("记下的内容")
        flip("记录剪贴板历史")
        answer(DialogInterface.BUTTON_NEGATIVE)
        assertTrue(switchBeside("记录剪贴板历史").isChecked)
        assertTrue(settingsPreferences().getBoolean("clipboard_enabled", true))
        assertEquals(listOf("记下的内容"), history())

        flip("记录剪贴板历史")
        answer(DialogInterface.BUTTON_POSITIVE)
        assertFalse(settingsPreferences().getBoolean("clipboard_enabled", true))
        assertEquals(emptyList<String>(), history())
    }
}
