/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.services

import android.content.Context
import app.msime.android.R
import app.msime.android.net.FailureReason

fun ConnectionOutcome.Failed.describe(context: Context): String = listOfNotNull(
    context.getString(reason.text),
    status?.takeIf { it !in 200..299 }?.let { "HTTP $it" },
    detail.ifEmpty { null }
).joinToString(" · ")

private val FailureReason.text: Int
    get() = when (this) {
        FailureReason.KEY -> R.string.connection_failed_key
        FailureReason.ADDRESS -> R.string.connection_failed_address
        FailureReason.QUOTA -> R.string.connection_failed_quota
        FailureReason.TIMEOUT -> R.string.connection_failed_timeout
        FailureReason.UNREACHABLE -> R.string.connection_failed_unreachable
        FailureReason.KEY_MOVED -> R.string.secret_other_address
        FailureReason.KEY_MISSING -> R.string.connection_failed_key_missing
        FailureReason.RESPONSE -> R.string.connection_failed_response
        FailureReason.SERVER -> R.string.connection_failed_server
    }
