/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.ime

import android.view.View
import app.msime.android.R
import app.msime.android.core.MsimeEngine
import app.msime.android.keyboard.KeyboardView
import app.msime.android.keyboard.LiftSpace
import app.msime.android.panels.KeyboardAdjustView
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import app.msime.android.settings.read
import app.msime.android.settings.ui.SettingSliders
import kotlin.math.roundToInt

fun liftDp(settings: SettingsStore): Int = settings.read(SettingKeys.AndroidKeyboardBottomLift)
    .coerceIn(SettingKeys.AndroidKeyboardBottomLift.MIN, SettingKeys.AndroidKeyboardBottomLift.MAX)

class ChromeAdjust(
    private val settings: SettingsStore,
    private val engine: () -> MsimeEngine,
    private val host: KeyboardChrome.Host,
    private val softKeys: () -> Boolean
) {
    private class Views(root: View) {
        val overlay: KeyboardAdjustView = root.findViewById(R.id.keyboard_adjust)
        val column: View = root.findViewById(R.id.panel_root)
        val keyboard: KeyboardView = root.findViewById(R.id.keyboard_view)
        val lift: LiftSpace = root.findViewById(R.id.lift_space)
    }

    private var views: Views? = null
    private var pendingHeight: Int? = null
    private var pendingLift: Int? = null
    private var baseHeight = 0
    private var baseLift = 0
    private var automatic = 0
    private var heights = IntRange.EMPTY

    fun attach(root: View) {
        val attached = Views(root)
        views = attached
        attached.overlay.listener = object : KeyboardAdjustView.Listener {
            override fun onDragStart() {
                baseHeight = attached.keyboard.height
                baseLift = pendingLift ?: liftDp(settings)
                automatic = automaticHeightPercent(attached.keyboard.resources, settings.keyboardType())
                heights = SettingSliders.heightRange { automatic }
            }

            override fun onDrag(edge: KeyboardAdjustView.Edge, up: Float) = when (edge) {
                KeyboardAdjustView.Edge.TOP -> dragHeight(attached, up)
                KeyboardAdjustView.Edge.BOTTOM -> dragLift(attached, up)
            }

            override fun onRestore() = restore(attached)

            override fun onDone() = save(attached)
        }
    }

    fun open() {
        val current = views ?: return
        if (!softKeys()) return host.openSettings()
        if (!host.ready() || host.talking()) return
        if (engine().composing()) {
            current.overlay.context.toast(current.overlay.context.getString(R.string.adjust_composing))
            return
        }
        host.closePanels()
        pendingHeight = null
        pendingLift = null
        current.column.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        current.overlay.show()
    }

    fun cancel(): Boolean {
        val current = views ?: return false
        if (current.overlay.visibility != View.VISIBLE) return false
        close(current)
        current.lift.liftDp = liftDp(settings)
        return true
    }

    private fun close(current: Views) {
        current.overlay.hide()
        current.column.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        current.keyboard.draggedHeight = null
    }

    private fun dragHeight(current: Views, up: Float) {
        val screen = current.keyboard.resources.displayMetrics.heightPixels
        val lowest = minOf(screen * heights.first / 100, baseHeight)
        val tallest = maxOf(screen * heights.last / 100, baseHeight)
        val height = (baseHeight + up).roundToInt().coerceIn(lowest, tallest)
        current.keyboard.draggedHeight = height
        val percent = (height * 100f / screen).roundToInt()
        pendingHeight = if (percent == automatic) SettingKeys.AndroidKeyboardHeightPercent.DEFAULT else percent
    }

    private fun dragLift(current: Views, up: Float) {
        val density = current.lift.resources.displayMetrics.density
        val lift = (baseLift + up / density).roundToInt()
            .coerceIn(SettingKeys.AndroidKeyboardBottomLift.MIN, SettingKeys.AndroidKeyboardBottomLift.MAX)
        pendingLift = lift
        current.lift.liftDp = lift
    }

    private fun restore(current: Views) {
        pendingHeight = SettingKeys.AndroidKeyboardHeightPercent.DEFAULT
        pendingLift = SettingKeys.AndroidKeyboardBottomLift.DEFAULT
        current.keyboard.draggedHeight = pendingHeight
        current.lift.liftDp = SettingKeys.AndroidKeyboardBottomLift.DEFAULT
    }

    private fun save(current: Views) {
        pendingHeight?.let { settings.setInt(SettingKeys.AndroidKeyboardHeightPercent.STORAGE, it) }
        pendingLift?.let { settings.setInt(SettingKeys.AndroidKeyboardBottomLift.STORAGE, it) }
        host.restyle()
        close(current)
    }
}
