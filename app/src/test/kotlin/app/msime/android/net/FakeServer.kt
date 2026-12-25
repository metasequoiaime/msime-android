package app.msime.android.net

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLContext
import kotlin.concurrent.thread

class Seen(val method: String, val target: String, val headers: Map<String, String>, val body: ByteArray)

class Exchange(val request: Seen, private val socket: Socket) {
    var keepOpen = false
        private set

    fun write(text: String) = write(text.toByteArray())

    fun write(bytes: ByteArray) {
        socket.getOutputStream().write(bytes)
        socket.getOutputStream().flush()
    }

    fun respond(status: Int, body: String = "", headers: List<String> = emptyList(), keepAlive: Boolean = false) =
        respond(status, body.toByteArray(), headers, keepAlive)

    fun respond(status: Int, body: ByteArray, headers: List<String> = emptyList(), keepAlive: Boolean = false) {
        head(status, listOf("Content-Length: ${body.size}") + headers, keepAlive)
        write(body)
    }

    fun head(status: Int, headers: List<String>, keepAlive: Boolean = false) {
        keepOpen = keepAlive
        val connection = if (keepAlive) "keep-alive" else "close"
        write(
            "HTTP/1.1 $status X\r\n" +
                (headers + "Connection: $connection").joinToString("") { "$it\r\n" } + "\r\n"
        )
    }

    fun clientCloses(millis: Int): Boolean {
        socket.soTimeout = millis
        return try {
            socket.getInputStream().read() == -1
        } catch (e: SocketTimeoutException) {
            false
        } catch (e: IOException) {
            true
        }
    }
}

class FakeServer(private val tls: SSLContext? = null, private val handler: (Exchange) -> Unit) : Closeable {
    private val loopback = InetAddress.getByName("127.0.0.1")
    private val server: ServerSocket =
        tls?.serverSocketFactory?.createServerSocket(0, 50, loopback) ?: ServerSocket(0, 50, loopback)
    private val sockets = CopyOnWriteArrayList<Socket>()
    val requests = CopyOnWriteArrayList<Seen>()
    val connections = AtomicInteger()
    val closedAfterResponse = CountDownLatch(1)
    val port: Int get() = server.localPort
    val url: String get() = "${if (tls == null) "http" else "https"}://127.0.0.1:$port"

    private val acceptor = thread(isDaemon = true) {
        while (!server.isClosed) {
            val socket = try {
                server.accept()
            } catch (e: IOException) {
                break
            }
            connections.incrementAndGet()
            sockets.add(socket)
            thread(isDaemon = true) { serve(socket) }
        }
    }

    private fun serve(socket: Socket) {
        try {
            socket.use {
                val input = socket.getInputStream()
                while (true) {
                    val seen = readRequest(input) ?: break
                    requests.add(seen)
                    val exchange = Exchange(seen, socket)
                    handler(exchange)
                    if (!exchange.keepOpen) break
                    if (seen.target.contains("then-close")) break
                }
            }
        } catch (ignored: IOException) {
        } finally {
            closedAfterResponse.countDown()
        }
    }

    private fun readLine(input: InputStream): String? {
        val line = ByteArrayOutputStream()
        while (true) {
            val next = input.read()
            if (next == -1) return null
            if (next == '\n'.code) return line.toString("ISO-8859-1").trimEnd('\r')
            line.write(next)
        }
    }

    private fun readRequest(input: InputStream): Seen? {
        val start = readLine(input)?.split(' ') ?: return null
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            headers[line.substringBefore(':').lowercase()] = line.substringAfter(':').trim()
        }
        val body = ByteArrayOutputStream()
        var left = headers["content-length"]?.toLong() ?: 0L
        val buffer = ByteArray(8192)
        while (left > 0) {
            val read = input.read(buffer, 0, minOf(left, buffer.size.toLong()).toInt())
            if (read == -1) break
            body.write(buffer, 0, read)
            left -= read
        }
        return Seen(start[0], start[1], headers, body.toByteArray())
    }

    fun awaitRequests(count: Int): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (requests.size < count && System.nanoTime() < deadline) Thread.sleep(5)
        return requests.size >= count
    }

    override fun close() {
        server.close()
        sockets.forEach { it.close() }
        acceptor.join(1000)
    }
}
