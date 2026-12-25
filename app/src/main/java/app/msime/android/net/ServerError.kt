/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

private val KEY_CODES = setOf(
    "AccessDenied", "AuthorizationHeaderMalformed", "ExpiredToken", "InvalidAccessKeyId", "InvalidToken",
    "SignatureDoesNotMatch", "authentication_error", "invalid_api_key", "permission_error"
)

private val ADDRESS_CODES = setOf(
    "InvalidBucketName",
    "NoSuchBucket",
    "PermanentRedirect",
    "TemporaryRedirect",
    "model_not_found",
    "not_found_error"
)

private val QUOTA_CODES = setOf(
    "QuotaExceeded",
    "SlowDown",
    "Throttling",
    "Throttling.User",
    "insufficient_quota",
    "rate_limit_error",
    "rate_limit_exceeded"
)

private val OTHER_CODES = setOf(
    "AccountProblem", "AllAccessDisabled", "EntityTooLarge", "InternalError", "InvalidArgument", "InvalidRequest",
    "KeyTooLongError", "MethodNotAllowed", "NoSuchKey", "NotImplemented", "RequestTimeTooSkewed", "RequestTimeout",
    "ServiceUnavailable", "api_error", "context_length_exceeded", "invalid_request_error", "overloaded_error",
    "server_error"
)

private val KNOWN_CODES = KEY_CODES + ADDRESS_CODES + QUOTA_CODES + OTHER_CODES

private val CODE_FIELD =
    Regex("\"(?:code|type)\"\\s*:\\s*\"([^\"]{1,64})\"|<(?:\\w+:)?Code>\\s*([^<]{1,64}?)\\s*</")

internal fun knownErrorCode(body: ByteArray): String? = CODE_FIELD.findAll(String(body, Charsets.UTF_8))
    .map { match -> match.groupValues[1].ifEmpty { match.groupValues[2] } }
    .firstOrNull { it in KNOWN_CODES }

enum class FailureReason { KEY, ADDRESS, QUOTA, TIMEOUT, UNREACHABLE, KEY_MOVED, KEY_MISSING, RESPONSE, SERVER }

val NetResult.Failure.reason: FailureReason
    get() = when (kind) {
        FailureKind.UNREACHABLE -> FailureReason.UNREACHABLE
        FailureKind.TIMEOUT -> FailureReason.TIMEOUT
        FailureKind.CREDENTIAL_ORIGIN -> FailureReason.KEY_MOVED
        FailureKind.CREDENTIAL_MISSING -> FailureReason.KEY_MISSING
        FailureKind.TOO_LARGE, FailureKind.NOT_JSON, FailureKind.NO_CONTENT -> FailureReason.RESPONSE
        FailureKind.REJECTED -> rejection(status, code)
    }

private fun rejection(status: Int?, code: String?): FailureReason = when {
    code in QUOTA_CODES || status == 402 || status == 429 -> FailureReason.QUOTA
    code in ADDRESS_CODES -> FailureReason.ADDRESS
    code in KEY_CODES || status == 401 || status == 403 -> FailureReason.KEY
    status == 404 || status == 405 || status in 300..399 -> FailureReason.ADDRESS
    else -> FailureReason.SERVER
}
