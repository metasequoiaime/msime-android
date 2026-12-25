/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.services

import app.msime.android.credentials.CredentialEditor
import app.msime.android.credentials.CredentialStatus
import app.msime.android.net.boundHost
import app.msime.android.net.hostOf
import app.msime.android.net.save
import app.msime.android.net.withScheme
import app.msime.android.settings.SettingsStore

internal val SECRET_ADDRESSES: Map<String, (SettingsStore) -> String> = mapOf(
    "tencent_tmt.secret_id" to { _ -> TENCENT },
    "tencent_tmt.secret_key" to { _ -> TENCENT },
    "aliyun_mt.secret_id" to { _ -> ALIYUN },
    "aliyun_mt.secret_key" to { _ -> ALIYUN },
    "niutrans.app_id" to { _ -> NIUTRANS },
    "niutrans.apikey" to { _ -> NIUTRANS }
)

private const val TENCENT = "https://tmt.tencentcloudapi.com"
private const val ALIYUN = "https://mt.aliyuncs.com"
private const val NIUTRANS = "https://api.niutrans.com"

fun secretAddress(id: String, settings: SettingsStore): String? = SECRET_ADDRESSES[id]?.invoke(settings)

fun s3Address(endpoint: String, bucket: String, pathStyle: Boolean): String {
    val complete = withScheme(endpoint.trim())
    return if (pathStyle) complete else complete.replaceFirst("://", "://${bucket.trim()}.")
}

fun CredentialEditor.saveSecret(id: String, value: String, settings: SettingsStore): Boolean =
    save(id, value, secretAddress(id, settings).orEmpty())

fun CredentialEditor.boundHost(id: String): String? = (status(id) as? CredentialStatus.Filled)?.boundHost()

fun targetHost(id: String, settings: SettingsStore): String? = secretAddress(id, settings)?.let(::hostOf)
