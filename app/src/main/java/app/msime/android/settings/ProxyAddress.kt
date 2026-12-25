/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.settings

class ProxyAddress private constructor(val host: String, val port: Int) {
    override fun toString(): String = if (':' in host) "[$host]:$port" else "$host:$port"

    companion object {
        private val NAMED = Regex("""([A-Za-z0-9._-]+):(\d{1,5})""")
        private val BRACKETED = Regex("""\[([0-9A-Fa-f.]*:[0-9A-Fa-f.]*:[0-9A-Fa-f:.]*)]:(\d{1,5})""")

        fun parse(text: String): ProxyAddress? {
            val trimmed = text.trim()
            val bare = if (trimmed.startsWith("http://", ignoreCase = true)) trimmed.substring(7) else trimmed
            val address = bare.trimEnd('/')
            val match = NAMED.matchEntire(address) ?: BRACKETED.matchEntire(address) ?: return null
            val port = match.groupValues[2].toInt()
            return if (port in 1..65535) ProxyAddress(match.groupValues[1], port) else null
        }
    }
}
