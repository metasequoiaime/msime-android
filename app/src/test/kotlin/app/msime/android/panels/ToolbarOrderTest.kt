/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

import app.msime.android.settings.SettingKeys
import app.msime.android.settings.ToolbarSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private val rules =
    ToolbarRules(listOf("settings", "trad", "clipboard", "skin"), SettingKeys.AndroidToolbarItems.MAX_ITEMS - 4)

class ToolbarOrderTest {
    private fun order(vararg ids: String) = ToolbarOrder.of(ids.toList(), rules)
    private val factory = ToolbarOrder.of(rules.factory, rules)

    @Test
    fun everyIdInTheContractHasATool() =
        assertEquals(SettingKeys.AndroidToolbarItems.ITEMS, ToolbarTool.entries.map { it.id })

    @Test
    fun unknownRepeatedAndSurplusIdsAreSkipped() {
        assertEquals(listOf("skin", "width"), order("skin", "nope", "skin", "width").ids)
        assertEquals(
            listOf("settings", "trad", "clipboard", "skin", "symbols", "punct"),
            order("settings", "trad", "clipboard", "skin", "symbols", "punct", "width", "ai").ids
        )
    }

    @Test
    fun theButtonsThatAreAlwaysThereTakeNoPlace() {
        assertEquals(
            listOf("skin", "width", "trad", "punct", "symbols", "ai"),
            order("emoji", "skin", "hide", "width", "trad", "punct", "symbols", "ai").ids
        )
        assertEquals(
            ToolbarSettings.ALWAYS_SHOWN,
            (ToolbarTool.entries - ToolbarTool.arrangeable.toSet()).map { it.id }.toSet()
        )
    }

    @Test
    fun movingAToolReordersTheOthers() {
        assertEquals(listOf("skin", "settings", "trad", "clipboard"), factory.move(ToolbarTool.SKIN, 0).ids)
        assertEquals(listOf("trad", "clipboard", "skin", "settings"), factory.move(ToolbarTool.SETTINGS, 99).ids)
    }

    @Test
    fun aToolDraggedToTheEndUnderFixedEndsStaysBeforeTheClosingButtons() {
        val arranged = order("menu", "clipboard", "emoji", "phrases", "trad", "mic", "hide")
        assertEquals(
            listOf("menu", "emoji", "phrases", "trad", "clipboard", "mic", "hide"),
            arranged.move(ToolbarTool.CLIPBOARD, 99).saved
        )
    }

    @Test
    fun togglingRemovesOrAppends() {
        assertEquals(listOf("settings", "clipboard", "skin"), factory.toggle(ToolbarTool.TRAD)!!.ids)
        assertEquals(rules.factory + "one_handed", factory.toggle(ToolbarTool.ONE_HANDED)!!.ids)
    }

    @Test
    fun aFullBarRefusesAnotherToolButStillRemoves() {
        val full = order("settings", "trad", "clipboard", "skin", "symbols", "punct")
        assertNull(full.toggle(ToolbarTool.WIDTH))
        assertEquals(5, full.toggle(ToolbarTool.PUNCT)!!.ids.size)
    }
}
