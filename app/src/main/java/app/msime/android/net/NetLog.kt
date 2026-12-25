/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

fun interface NetLog {
    fun record(line: String)
}

internal fun logLine(request: NetRequest, status: Int?, failure: FailureKind?, millis: Long): String =
    "${request.feature.name.lowercase()} ${request.provider} ${request.endpoint.host} " +
        "status=${status ?: "-"} ${failure?.name?.lowercase() ?: "ok"} ${millis}ms"
