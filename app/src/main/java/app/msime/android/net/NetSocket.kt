/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicBoolean
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString

interface NetSocketListener {
    fun message(bytes: ByteArray)

    fun closed()

    fun failed(result: NetResult)
}

interface NetSocket {
    fun send(bytes: ByteArray)

    fun close()
}

internal class LiveSocket(
    private val cancellation: Cancellation,
    private val listener: NetSocketListener,
    private val post: (() -> Unit) -> Unit,
    private val refusal: () -> NetRefusal?,
    private val record: (NetResult.Failure?) -> Unit,
    private val finished: () -> Unit
) : WebSocketListener(),
    NetSocket {
    @Volatile
    private var socket: WebSocket? = null
    private val done = AtomicBoolean()

    fun attach(webSocket: WebSocket) {
        socket = webSocket
        cancellation.onCancel {
            done.set(true)
            webSocket.cancel()
            finished()
        }
    }

    fun refuse(reason: NetRefusal) {
        post { end { listener.failed(NetResult.Refused(reason)) } }
    }

    fun fail(kind: FailureKind) {
        val failure = NetResult.Failure(kind)
        record(failure)
        post { end { listener.failed(failure) } }
    }

    override fun send(bytes: ByteArray) {
        if (!done.get()) socket?.send(bytes.toByteString())
    }

    override fun close() {
        if (!done.compareAndSet(false, true)) return
        if (socket?.close(NORMAL, null) == false) socket?.cancel()
        finished()
    }

    override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        val content = bytes.toByteArray()
        deliver { listener.message(content) }
    }

    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(NORMAL, null)
        record(null)
        deliver { end { listener.closed() } }
    }

    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
        if (done.get()) return
        val failure = when {
            response != null && response.code != SWITCHED ->
                NetResult.Failure(FailureKind.REJECTED, response.code)

            t is InterruptedIOException -> NetResult.Failure(FailureKind.TIMEOUT)

            else -> NetResult.Failure(FailureKind.UNREACHABLE)
        }
        record(failure)
        deliver { end { listener.failed(failure) } }
    }

    private fun deliver(event: () -> Unit) {
        post {
            if (!done.get()) {
                val reason = refusal()
                if (reason == null) {
                    event()
                } else {
                    socket?.cancel()
                    end { listener.failed(NetResult.Refused(reason)) }
                }
            }
        }
    }

    private fun end(event: () -> Unit) {
        if (!done.compareAndSet(false, true)) return
        finished()
        event()
    }

    private companion object {
        const val NORMAL = 1000
        const val SWITCHED = 101
    }
}
