/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

fun withScheme(address: String): String = if ("://" in address) address else "https://$address"

class Endpoint private constructor(internal val url: HttpUrl) {
    val host: String get() = url.host

    val address: String get() = url.toString()

    internal val origin: String get() = "${url.scheme}://${url.host}:${url.port}"

    internal val shownHost: String
        get() {
            val port = if (url.port == HttpUrl.defaultPort(url.scheme)) "" else ":${url.port}"
            val scheme = if (url.isHttps) "" else "http://"
            val name = if (':' in url.host) "[${url.host}]" else url.host
            return "$scheme$name$port"
        }

    internal val isLoopback: Boolean get() = url.host in LOOPBACK

    override fun toString() = "Endpoint($host)"

    companion object {
        private val SOCKET_SCHEME = Regex("^ws(s?)://", RegexOption.IGNORE_CASE)
        private val LOOPBACK = setOf("localhost", "127.0.0.1", "::1")

        fun builtIn(address: String): Endpoint? =
            parse(address)?.let(::Endpoint)?.takeIf { it.url.isHttps || it.isLoopback }

        fun userSupplied(text: String): Endpoint? {
            val address = text.trim()
            if (address.isEmpty()) return null
            return parse(withScheme(address))?.let(::Endpoint)
        }

        private fun parse(address: String): HttpUrl? =
            address.replaceFirst(SOCKET_SCHEME, "http$1://").toHttpUrlOrNull()
    }
}
