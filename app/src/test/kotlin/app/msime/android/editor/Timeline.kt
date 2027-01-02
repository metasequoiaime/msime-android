/*
 * SPDX-License-Identifier: GPL-3.0-only
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.editor

class Timeline {
    var now = 0L
        private set

    private var sequence = 0L
    private val lanes = ArrayList<Lane>()

    inner class Message(val due: Long, val order: Long, val action: () -> Unit)

    inner class Lane(var latency: Long) {
        private val waiting = ArrayDeque<Message>()

        init {
            lanes.add(this)
        }

        val head: Message? get() = waiting.firstOrNull()

        fun post(action: () -> Unit) {
            val due = maxOf(now + latency, waiting.lastOrNull()?.due ?: 0L)
            waiting.addLast(Message(due, sequence++, action))
        }

        fun runHead() = waiting.removeFirst().action()

        fun flush() = repeat(waiting.size) { if (waiting.isNotEmpty()) runHead() }
    }

    private fun nextLane(): Lane? = lanes.filter { it.head != null }
        .minWithOrNull(compareBy<Lane>({ it.head!!.due }, { it.head!!.order }))

    fun advance(millis: Long) = runUntil(now + millis)

    fun settle() = runUntil(Long.MAX_VALUE)

    private fun runUntil(end: Long) {
        var run = 0
        while (true) {
            val lane = nextLane()
            val due = lane?.head?.due
            if (lane == null || due == null || due > end) break
            check(run++ < MAX_MESSAGES) { "the editor never settles" }
            now = maxOf(now, due)
            lane.runHead()
        }
        if (end != Long.MAX_VALUE) now = end
    }

    private companion object {
        const val MAX_MESSAGES = 10_000
    }
}
