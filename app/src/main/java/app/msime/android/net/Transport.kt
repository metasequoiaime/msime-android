/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.net

import app.msime.android.settings.ProxyAddress
import app.msime.android.settings.SettingsStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink

internal class Attempt(val result: NetResult, val retryable: Boolean = false, val lostReusedConnection: Boolean = false)

internal class Transport(private val settings: SettingsStore, private val userCertificates: () -> KeyStore) {
    private val base by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .addNetworkInterceptor { chain ->
                chain.proceed(chain.request()).newBuilder().removeHeader("Retry-After").build()
            }
            .build()
    }

    fun attempt(request: NetRequest, attachment: Attachment, cancellation: Cancellation): Attempt {
        val connection = ConnectionWatch()
        val started = System.nanoTime()
        return try {
            val upload = (attachment.body ?: request.body)?.let { Upload(it, StallMeter(request.timeouts.stall)) }
            val call = client(request, connection).newCall(build(request, attachment, upload))
            cancellation.onCancel(call::cancel)
            call.execute().use { read(request, it, upload) }
        } catch (e: IOException) {
            failed(request, e, started, connection.reused)
        } catch (e: Exception) {
            Attempt(NetResult.Failure(FailureKind.UNREACHABLE))
        }
    }

    fun connect(request: NetRequest, attachment: Attachment, listener: WebSocketListener): WebSocket =
        client(request, EventListener.NONE).newWebSocket(build(request, attachment, null), listener)

    private fun failed(request: NetRequest, error: IOException, started: Long, reused: Boolean): Attempt {
        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        val timedOut = error is InterruptedIOException || error is StalledTransfer ||
            request.timeouts.totalMillis?.let { elapsed >= it } == true
        val distrusted = generateSequence<Throwable>(error) { it.cause }
            .any { it is CertificateException || it is SSLPeerUnverifiedException }
        val kind = if (timedOut) FailureKind.TIMEOUT else FailureKind.UNREACHABLE
        return Attempt(
            NetResult.Failure(kind),
            retryable = !distrusted,
            lostReusedConnection = reused && !timedOut && !distrusted
        )
    }

    private fun client(request: NetRequest, watch: EventListener): OkHttpClient {
        val timeouts = request.timeouts
        val builder = base.newBuilder()
            .connectTimeout(timeouts.connectMillis, TimeUnit.MILLISECONDS)
            .readTimeout(timeouts.idleMillis ?: 0, TimeUnit.MILLISECONDS)
            .writeTimeout(timeouts.idleMillis ?: 0, TimeUnit.MILLISECONDS)
            .callTimeout(timeouts.totalMillis ?: 0, TimeUnit.MILLISECONDS)
            .eventListener(watch)
        route(builder, request.endpoint, request.secrets != null)
        if (request.feature == NetFeature.SYNC && request.endpoint.url.isHttps) trustUserCertificates(builder)
        return builder.build()
    }

    private fun route(builder: OkHttpClient.Builder, endpoint: Endpoint, carriesSecrets: Boolean) {
        val mode = settings.proxyMode()
        if (endpoint.isLoopback || mode == "none") {
            builder.proxy(Proxy.NO_PROXY)
            return
        }
        val readable = carriesSecrets && !endpoint.url.isHttps
        val custom = if (mode == "custom" && !readable) ProxyAddress.parse(settings.proxyServer()) else null
        if (custom == null) {
            ProxySelector.getDefault()?.let(builder::proxySelector)
        } else {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(custom.host, custom.port)))
        }
    }

    private fun trustUserCertificates(builder: OkHttpClient.Builder) {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(userCertificates())
        val manager = factory.trustManagers.filterIsInstance<X509TrustManager>().first()
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf(manager), null)
        builder.sslSocketFactory(context.socketFactory, manager)
    }

    private fun build(request: NetRequest, attachment: Attachment, upload: Upload?): Request {
        val builder = Request.Builder().url(request.endpoint.url)
        for ((name, value) in request.headers + attachment.headers) builder.addHeader(name, value)
        val body = upload ?: if (request.method in NEEDS_BODY) Upload.empty() else null
        return builder.method(request.method, body).build()
    }

    private fun read(request: NetRequest, response: Response, upload: Upload?): Attempt {
        val status = response.code
        val headers = response.headers.names()
            .associate { it.lowercase() to response.headers.values(it).joinToString(", ") }
        val source = requireNotNull(response.body).byteStream()
        if (!response.isSuccessful) {
            val code = knownErrorCode(head(source, ERROR_BYTES))
            val failure = NetResult.Failure(FailureKind.REJECTED, status, headers, code)
            return Attempt(failure, retryable = status >= 500 || status == 429)
        }
        if (upload != null && !upload.complete) {
            return Attempt(NetResult.Failure(FailureKind.UNREACHABLE), retryable = true)
        }
        val target = request.saveTo
        val meter = StallMeter(request.timeouts.stall)
        if (target != null) {
            save(source, target, meter)
            return Attempt(NetResult.Success(status, headers, ByteArray(0)))
        }
        val tooLarge = Attempt(NetResult.Failure(FailureKind.TOO_LARGE, status, headers))
        if (requireNotNull(response.body).contentLength() > request.responseLimit) return tooLarge
        val collected = ByteArrayOutputStream()
        val fits = copy(source, collected, meter, request.responseLimit)
        return if (fits) Attempt(NetResult.Success(status, headers, collected.toByteArray())) else tooLarge
    }

    private fun head(source: InputStream, limit: Int): ByteArray {
        val collected = ByteArray(limit)
        var size = 0
        while (size < limit) {
            val count = source.read(collected, size, limit - size)
            if (count == -1) break
            size += count
        }
        return collected.copyOf(size)
    }

    private fun save(source: InputStream, target: File, meter: StallMeter) {
        val part = File(target.absoluteFile.parentFile, target.name + ".part")
        try {
            part.outputStream().use { copy(source, it, meter, Long.MAX_VALUE) }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        } finally {
            part.delete()
        }
    }

    private class ConnectionWatch : EventListener() {
        private var connected = false
        private var acquired = false

        val reused: Boolean get() = acquired && !connected

        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) {
            connected = true
        }

        override fun connectionAcquired(call: Call, connection: Connection) {
            acquired = true
        }
    }

    private class Upload(private val content: NetBody, private val meter: StallMeter) : RequestBody() {
        var complete = false
            private set

        override fun contentType() = content.contentType?.toMediaTypeOrNull()

        override fun contentLength(): Long = when (content) {
            is NetBody.Bytes -> content.bytes.size.toLong()
            is NetBody.FromFile -> content.file.length()
        }

        override fun writeTo(sink: BufferedSink) {
            val source = when (content) {
                is NetBody.Bytes -> content.bytes.inputStream()
                is NetBody.FromFile -> content.file.inputStream()
            }
            source.use { copy(it, sink.outputStream(), meter, Long.MAX_VALUE) }
            complete = true
        }

        companion object {
            fun empty() = Upload(NetBody.Bytes(ByteArray(0), null), StallMeter(null))
        }
    }

    private companion object {
        const val ERROR_BYTES = 4096
        val NEEDS_BODY = setOf("POST", "PUT", "PATCH", "PROPPATCH", "REPORT")

        fun copy(source: InputStream, sink: OutputStream, meter: StallMeter, limit: Long): Boolean {
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val count = source.read(buffer)
                if (count == -1) return true
                total += count
                if (total > limit) return false
                sink.write(buffer, 0, count)
                meter.add(count)
            }
        }
    }
}
