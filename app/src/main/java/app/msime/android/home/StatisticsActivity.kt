/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.home

import android.os.Bundle
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.msime.android.R
import app.msime.android.data.dataExecutor
import app.msime.android.data.statistics.CharCounts
import app.msime.android.data.statistics.Retention
import app.msime.android.data.statistics.Snapshot
import app.msime.android.data.statistics.StatisticsStore
import app.msime.android.data.statistics.StatisticsSummary
import app.msime.android.data.statistics.carryOverLegacyCounts
import app.msime.android.data.statistics.speed
import app.msime.android.data.statistics.summarize
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.theme.ThemeManager
import app.msime.android.theme.Ui
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import java.time.LocalDate
import kotlin.math.roundToInt

class StatisticsActivity : AppCompatActivity() {
    private lateinit var settings: SettingsStore
    private lateinit var store: StatisticsStore
    private lateinit var switch: MaterialSwitch
    private lateinit var body: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyToActivity(this)
        super.onCreate(savedInstanceState)
        settings = SettingsStore(this)
        store = StatisticsStore(this)
        val content = pageContent(getString(R.string.statistics_title))
        val card = Ui.card(this)
        switch = Ui.switchView(this)
        switch.isChecked = enabled()
        switch.setOnCheckedChangeListener { _, checked ->
            if (checked != enabled()) {
                settings.setBool(SettingKeys.StatisticsEnabled.STORAGE, checked)
                reload()
            }
        }
        val row = Ui.row(
            this,
            0,
            getString(R.string.statistics_switch),
            getString(R.string.statistics_explanation),
            switch
        ) { switch.toggle() }
        inner(card).addView(row)
        content.addView(card)
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        content.addView(body)
    }

    override fun onStart() {
        super.onStart()
        reload()
    }

    private fun enabled(): Boolean =
        settings.getBool(SettingKeys.StatisticsEnabled.STORAGE, SettingKeys.StatisticsEnabled.DEFAULT)

    private fun reload(change: () -> Unit = {}) {
        dataExecutor.execute {
            change()
            carryOverLegacyCounts(settings, store)
            val snapshot = store.read()
            runOnUiThread { if (!isDestroyed) render(snapshot) }
        }
    }

    private fun render(snapshot: Snapshot) {
        body.removeAllViews()
        switch.isChecked = enabled()
        val today = LocalDate.now()
        val summary = summarize(snapshot.days, today)
        val hasData = summary.recordedDays > 0 || snapshot.carriedOver != null
        if (!enabled() && !hasData) return
        if (!enabled()) note(body, getString(R.string.statistics_off))
        if (!hasData) note(body, getString(R.string.statistics_empty))
        if (summary.recordedDays > 0) renderViews(snapshot, summary, today)
        snapshot.carriedOver?.let {
            note(body, getString(R.string.statistics_carried_over, it.chars, it.keyPresses))
        }
        renderCleanup(hasData)
    }

    private fun renderViews(snapshot: Snapshot, summary: StatisticsSummary, today: LocalDate) {
        val numbers = section(R.string.statistics_overview)
        metric(numbers, "今日输入", "${summary.today.total} 字")
        metric(numbers, "累计输入", "${summary.total.total} 字")
        metric(numbers, "记录天数", "${summary.recordedDays} 天")
        metric(numbers, "日均", "${summary.dailyAverage.roundToInt()} 字")
        metric(numbers, "连续输入", "${summary.currentStreak} 天")
        metric(numbers, "历史最长", "${summary.longestStreak} 天")
        metric(numbers, "首选命中率", formatRate(summary.firstChoiceRate))

        val speeds = section(R.string.statistics_speed)
        metric(speeds, "今日速度", formatSpeed(summary.todaySpeed))
        metric(speeds, "平均速度", formatSpeed(summary.averageSpeed))
        metric(speeds, "最快一天", summary.fastest?.let { "${formatSpeed(it.speed)}（${it.date}）" } ?: "–")
        metric(speeds, "最高日", summary.peak?.let { "${it.chars} 字（${it.date}）" } ?: "–")

        val calendar = section(R.string.statistics_calendar)
        val picked = TextView(this)
        val scroll = HorizontalScrollView(this)
        scroll.addView(
            HeatCalendarView(this, heatCalendar(snapshot.days, today)) {
                picked.text = getString(R.string.statistics_picked, it.date.toString(), it.chars)
            }
        )
        calendar.addView(scroll)
        calendar.addView(picked)
        scroll.post { scroll.fullScroll(HorizontalScrollView.FOCUS_RIGHT) }

        val hours = section(R.string.statistics_hours)
        hours.addView(
            HourBarsView(this, hoursOf(snapshot.hours, today)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 120f))
        )

        renderShares(summary.total)

        val recent = section(R.string.statistics_recent)
        for (day in recentDays(snapshot.days, today)) {
            metric(
                recent,
                day.date.toString(),
                "${day.chars.total} 字 · ${formatDuration(day.activeMillis)} · " +
                    formatSpeed(speed(day.chars, day.activeMillis))
            )
        }
    }

    private fun renderShares(total: CharCounts) {
        val shares = section(R.string.statistics_shares)
        val classes = listOf(
            "中文" to total.chinese,
            "英文" to total.latin,
            "数字" to total.digit,
            "标点" to total.punctuation,
            "其他" to total.other
        )
        for ((name, chars) in classes) {
            val rate = if (total.total == 0) null else chars.toDouble() / total.total
            metric(shares, name, "$chars 字 · ${formatRate(rate)}")
        }
    }

    private fun renderCleanup(hasData: Boolean) {
        val cleanup = section(R.string.statistics_cleanup)
        val names = resources.getStringArray(R.array.statistics_retention_names)
        fun chosen() = Retention.of(
            settings.getString(SettingKeys.StatisticsRetention.STORAGE, SettingKeys.StatisticsRetention.DEFAULT)
        )
        lateinit var value: TextView
        value = Ui.valueRow(cleanup, this, getString(R.string.statistics_retention), names[chosen().ordinal]) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.statistics_retention)
                .setSingleChoiceItems(names, chosen().ordinal) { dialog, which ->
                    settings.setString(SettingKeys.StatisticsRetention.STORAGE, Retention.entries[which].stored)
                    value.text = names[which]
                    dialog.dismiss()
                }
                .show()
        }
        note(cleanup, getString(R.string.statistics_retention_note))
        if (!hasData) return
        val clear = Ui.button(this, getString(R.string.statistics_clear), true)
        clear.setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.statistics_clear)
                .setMessage(R.string.statistics_clear_warning)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    reload {
                        store.clear()
                        settings.clearStats()
                    }
                }
                .show()
        }
        cleanup.addView(clear)
    }

    private fun section(title: Int): LinearLayout {
        body.addView(Ui.sectionHeader(this, getString(title)))
        val card = Ui.card(this)
        body.addView(card)
        return inner(card)
    }

    private fun metric(parent: LinearLayout, name: String, value: String) {
        val text = TextView(this)
        text.text = value
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        parent.addView(Ui.row(this, 0, name, null, text, null))
    }
}
