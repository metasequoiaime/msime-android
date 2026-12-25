/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.services

import android.content.Context
import app.msime.android.credentials.CredentialVault
import app.msime.android.net.Endpoint
import app.msime.android.net.FailureKind
import app.msime.android.net.FailureReason
import app.msime.android.net.NetBody
import app.msime.android.net.NetClient
import app.msime.android.net.NetFeature
import app.msime.android.net.NetGate
import app.msime.android.net.NetRefusal
import app.msime.android.net.NetRequest
import app.msime.android.net.NetResult
import app.msime.android.net.NetTimeouts
import app.msime.android.net.SecretUse
import app.msime.android.net.reason
import app.msime.android.settings.SettingsStore

typealias ConnectionFailure = FailureKind

sealed interface ConnectionOutcome {
    object Passed : ConnectionOutcome

    class Failed(val failure: ConnectionFailure, val status: Int?, val detail: String, val reason: FailureReason) :
        ConnectionOutcome
}

fun interface PendingConnectionTest {
    fun cancel()
}

internal val connectionTestsOnly = NetGate { _, connectionTest ->
    if (connectionTest) null else NetRefusal.SWITCHED_OFF
}

fun connectionTestRequest(
    feature: NetFeature,
    provider: String,
    endpoint: Endpoint,
    method: String = "GET",
    headers: List<Pair<String, String>> = emptyList(),
    body: NetBody? = null,
    secrets: SecretUse? = null
) = NetRequest(
    feature = feature,
    provider = provider,
    endpoint = endpoint,
    timeouts = NetTimeouts.TEST,
    method = method,
    headers = headers,
    body = body,
    responseLimit = NetRequest.TEST_LIMIT,
    connectionTest = true,
    secrets = secrets
)

class ConnectionTester(private val client: NetClient) {
    constructor(context: Context) : this(
        NetClient(
            SettingsStore(context),
            connectionTestsOnly,
            context.applicationContext.mainExecutor,
            DiagnosticNetLog.of(context),
            credentials = CredentialVault.open(context)
        )
    )

    fun test(
        request: NetRequest,
        inspect: (NetResult.Success) -> ConnectionFailure? = { null },
        onOutcome: (ConnectionOutcome) -> Unit
    ): PendingConnectionTest {
        require(request.connectionTest)
        val sent = client.send(request) { onOutcome(outcome(it, inspect)) }
        return PendingConnectionTest(sent::cancel)
    }

    private fun outcome(result: NetResult, inspect: (NetResult.Success) -> ConnectionFailure?): ConnectionOutcome =
        when (result) {
            is NetResult.Success -> inspect(result)
                ?.let { ConnectionOutcome.Failed(it, result.status, "", FailureReason.RESPONSE) }
                ?: ConnectionOutcome.Passed

            is NetResult.Failure ->
                ConnectionOutcome.Failed(result.kind, result.status, result.code.orEmpty(), result.reason)

            is NetResult.Refused, NetResult.Cancelled ->
                ConnectionOutcome.Failed(FailureKind.UNREACHABLE, null, "", FailureReason.UNREACHABLE)
        }
}
