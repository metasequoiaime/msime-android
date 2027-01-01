/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.panels

enum class ToolbarLayout { FIXED, FREE }

class ToolbarRules(
    val factory: List<String>,
    val capacity: Int,
    val layout: ToolbarLayout = ToolbarLayout.FIXED,
    val microphoneListed: Boolean = true
) {
    val arrangeable: List<ToolbarTool> = ToolbarTool.entries.filter {
        it in ToolbarTool.arrangeable || (layout == ToolbarLayout.FREE && it == ToolbarTool.EMOJI)
    }
}

private val ToolbarTool.takesPlace: Boolean get() = !fixed

private val ToolbarTool.closesRow: Boolean get() = this == ToolbarTool.MIC || this == ToolbarTool.HIDE

class ToolbarOrder private constructor(private val kept: List<ToolbarTool>, private val rules: ToolbarRules) {
    val layout: ToolbarLayout get() = rules.layout

    val placed: List<ToolbarTool> = when (rules.layout) {
        ToolbarLayout.FIXED -> kept.filter { it in rules.arrangeable }
        ToolbarLayout.FREE -> kept
    }

    val tools: List<ToolbarTool> = placed.filter { it != ToolbarTool.MIC || rules.microphoneListed }

    val ids: List<String> get() = tools.map { it.id }

    val saved: List<String> get() = kept.map { it.id }

    val arrangeable: List<ToolbarTool> get() = rules.arrangeable

    val full: Boolean get() = kept.count { it.takesPlace } >= rules.capacity

    fun removable(tool: ToolbarTool): Boolean = tool in rules.arrangeable

    fun toggle(tool: ToolbarTool): ToolbarOrder? = when {
        tool.anchor -> this
        tool in kept -> ToolbarOrder(kept - tool, rules)
        full && tool.takesPlace -> null
        else -> ToolbarOrder(added(tool), rules)
    }

    private fun added(tool: ToolbarTool): List<ToolbarTool> {
        val closing = kept.takeLastWhile { it.closesRow }.size
        return kept.dropLast(closing) + tool + kept.takeLast(closing)
    }

    fun move(tool: ToolbarTool, index: Int): ToolbarOrder {
        val from = tools.indexOf(tool)
        val others = tools - tool
        val target = index.coerceIn(0, others.size)
        if (from < 0 || target == from) return this
        val moved = (kept - tool).toMutableList()
        val at = if (target < others.size) moved.indexOf(others[target]) else moved.indexOf(others.last()) + 1
        moved.add(at, tool)
        return ToolbarOrder(moved, rules)
    }

    fun restored(): ToolbarOrder = of(rules.factory, rules)

    companion object {
        fun of(ids: List<String>, rules: ToolbarRules): ToolbarOrder {
            var places = rules.capacity
            val kept = ids.mapNotNull(ToolbarTool::of).distinct().filter { !it.takesPlace || places-- > 0 }
            return ToolbarOrder(if (rules.layout == ToolbarLayout.FREE) completed(kept) else kept, rules)
        }

        private fun completed(kept: List<ToolbarTool>): List<ToolbarTool> {
            val closing = listOf(ToolbarTool.MIC, ToolbarTool.HIDE) - kept.toSet()
            if (ToolbarTool.MENU in kept) return kept + closing
            val emoji = listOf(ToolbarTool.EMOJI) - kept.toSet()
            return listOf(ToolbarTool.MENU) + emoji + kept + closing
        }
    }
}
