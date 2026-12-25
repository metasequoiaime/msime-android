/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import java.io.File

sealed interface NetBody {
    val contentType: String?

    class Bytes(val bytes: ByteArray, override val contentType: String?) : NetBody

    class FromFile(val file: File, override val contentType: String?) : NetBody
}

class Stall(val windowMillis: Long, val minimumBytes: Long)

class NetTimeouts(val connectMillis: Long, val idleMillis: Long?, val totalMillis: Long?, val stall: Stall? = null) {
    companion object {
        private val SYNC_STALL = Stall(windowMillis = 60_000, minimumBytes = 60L * 1024)

        val CLOUD = NetTimeouts(2_000, 2_000, null)
        val AI = NetTimeouts(2_500, null, 8_000)
        val AI_REASONING = NetTimeouts(2_500, null, 30_000)
        val AI_SELECTOR = NetTimeouts(1_500, null, 2_500)
        val TEST = NetTimeouts(5_000, null, 15_000)
        val SYNC_TRANSFER = NetTimeouts(15_000, 60_000, null, SYNC_STALL)
        val SYNC_LIST = NetTimeouts(15_000, 60_000, 120_000)
        val SYNC_DELETE = NetTimeouts(15_000, 60_000, 60_000)
    }
}

class NetRequest(
    val feature: NetFeature,
    provider: String,
    val endpoint: Endpoint,
    val timeouts: NetTimeouts,
    val method: String = "GET",
    val headers: List<Pair<String, String>> = emptyList(),
    val body: NetBody? = null,
    val responseLimit: Long = DEFAULT_LIMIT,
    val retryDelaysMillis: List<Long> = emptyList(),
    val saveTo: File? = null,
    val connectionTest: Boolean = false,
    val secrets: SecretUse? = null
) {
    val provider: String = if (PROVIDER.matches(provider)) provider else "other"

    override fun toString() = "NetRequest($feature, $provider, $method, ${endpoint.host})"

    companion object {
        const val DEFAULT_LIMIT = 1L shl 20
        const val MODEL_LIST_LIMIT = 16L shl 20
        const val TEST_LIMIT = 256L shl 10
        val SYNC_RETRY_DELAYS = listOf(200L, 800L)

        private val PROVIDER = Regex("[a-z0-9._-]{1,32}")
    }
}
