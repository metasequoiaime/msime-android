/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import app.msime.android.credentials.CredentialVault
import app.msime.android.settings.SettingsStore
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class NetClient(
    settings: SettingsStore,
    private val gate: NetGate,
    private val deliver: Executor,
    private val log: NetLog,
    userCertificates: () -> KeyStore = ::androidTrustStore,
    private val credentials: CredentialVault?
) {
    private val transport = Transport(settings, userCertificates)
    private val running = ConcurrentHashMap<Cancellation, NetFeature>()
    private val workers by lazy {
        Executors.newCachedThreadPool { Thread(it, "msime-net").apply { isDaemon = true } }
    }

    fun send(request: NetRequest, onResult: (NetResult) -> Unit): Cancellation {
        val cancellation = Cancellation()
        running[cancellation] = request.feature
        val refusal = gate.refusal(request.feature, request.connectionTest)
        if (refusal != null) {
            post(request, cancellation, NetResult.Refused(refusal), onResult)
        } else {
            workers.execute { post(request, cancellation, perform(request, cancellation), onResult) }
        }
        return cancellation
    }

    fun execute(request: NetRequest, cancellation: Cancellation = Cancellation()): NetResult {
        gate.refusal(request.feature, request.connectionTest)?.let { return NetResult.Refused(it) }
        running[cancellation] = request.feature
        return try {
            perform(request, cancellation)
        } finally {
            running.remove(cancellation)
        }
    }

    fun open(request: NetRequest, listener: NetSocketListener): NetSocket {
        val cancellation = Cancellation()
        running[cancellation] = request.feature
        val started = System.nanoTime()
        val socket = LiveSocket(
            cancellation = cancellation,
            listener = listener,
            post = { task -> deliver.execute(task) },
            refusal = { gate.refusal(request.feature, request.connectionTest) },
            record = { failure ->
                val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
                log.record(logLine(request, failure?.status, failure?.kind, millis))
            },
            finished = { running.remove(cancellation) }
        )
        val refusal = gate.refusal(request.feature, request.connectionTest)
        if (refusal != null) {
            socket.refuse(refusal)
            return socket
        }
        try {
            when (val clearance = credentials?.transportSecrets.clear(request)) {
                is Clearance.Withhold -> socket.fail(clearance.kind)
                is Clearance.Send -> socket.attach(transport.connect(request, clearance.attachment, socket))
            }
        } catch (e: Exception) {
            socket.fail(FailureKind.UNREACHABLE)
        }
        return socket
    }

    fun cancelInput() = cancel { it.followsInput }

    fun cancelAll() = cancel { true }

    private fun cancel(which: (NetFeature) -> Boolean) {
        for ((cancellation, feature) in running) {
            if (which(feature)) cancellation.cancel()
        }
    }

    private fun post(
        request: NetRequest,
        cancellation: Cancellation,
        result: NetResult,
        onResult: (NetResult) -> Unit
    ) {
        deliver.execute {
            running.remove(cancellation)
            if (!cancellation.cancelled && !outdated(request, result)) onResult(result)
        }
    }

    private fun outdated(request: NetRequest, result: NetResult): Boolean =
        request.feature.followsInput && result !is NetResult.Refused &&
            gate.refusal(request.feature, request.connectionTest) != null

    private fun perform(request: NetRequest, cancellation: Cancellation): NetResult {
        val clearance = try {
            credentials?.transportSecrets.clear(request)
        } catch (e: Exception) {
            Clearance.Withhold(FailureKind.UNREACHABLE)
        }
        val attachment = when (clearance) {
            is Clearance.Withhold -> return unsent(request, clearance.kind)
            is Clearance.Send -> clearance.attachment
        }
        var retries = 0
        var replacedConnection = false
        while (true) {
            if (cancellation.cancelled) return NetResult.Cancelled
            val started = System.nanoTime()
            val attempt = transport.attempt(request, attachment, cancellation)
            if (cancellation.cancelled) return NetResult.Cancelled
            record(request, attempt.result, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started))
            when {
                attempt.lostReusedConnection && !replacedConnection && request.method in REPEATABLE ->
                    replacedConnection = true

                attempt.retryable && retries < request.retryDelaysMillis.size -> {
                    if (!cancellation.pause(request.retryDelaysMillis[retries++])) return NetResult.Cancelled
                }

                else -> return attempt.result
            }
        }
    }

    private fun unsent(request: NetRequest, kind: FailureKind): NetResult {
        val result = NetResult.Failure(kind)
        record(request, result, 0)
        return result
    }

    private fun record(request: NetRequest, result: NetResult, millis: Long) {
        val success = result as? NetResult.Success
        val failure = result as? NetResult.Failure
        log.record(logLine(request, success?.status ?: failure?.status, failure?.kind, millis))
    }

    private companion object {
        val REPEATABLE = setOf("GET", "HEAD", "PUT", "DELETE", "OPTIONS", "PROPFIND")
    }
}

private fun androidTrustStore(): KeyStore = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
