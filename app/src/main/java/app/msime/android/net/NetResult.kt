/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

enum class FailureKind {
    UNREACHABLE,
    TIMEOUT,
    REJECTED,
    TOO_LARGE,
    NOT_JSON,
    NO_CONTENT,
    CREDENTIAL_ORIGIN,
    CREDENTIAL_MISSING
}

sealed interface NetResult {
    class Success(val status: Int, val headers: Map<String, String>, val body: ByteArray) : NetResult {
        override fun toString() = "Success($status)"
    }

    class Failure(
        val kind: FailureKind,
        val status: Int? = null,
        val headers: Map<String, String> = emptyMap(),
        val code: String? = null
    ) : NetResult {
        override fun toString() = "Failure($kind, $status)"
    }

    class Refused(val reason: NetRefusal) : NetResult {
        override fun toString() = "Refused($reason)"
    }

    object Cancelled : NetResult {
        override fun toString() = "Cancelled"
    }
}

sealed interface Decoded<out T> {
    class Value<T>(val value: T) : Decoded<T>

    class Failed(val kind: FailureKind) : Decoded<Nothing>
}

fun <T : Any> NetResult.Success.decode(parse: (String) -> T?): Decoded<T> {
    val value = try {
        parse(String(body, Charsets.UTF_8))
    } catch (e: Exception) {
        return Decoded.Failed(FailureKind.NOT_JSON)
    }
    return if (value == null) Decoded.Failed(FailureKind.NO_CONTENT) else Decoded.Value(value)
}
