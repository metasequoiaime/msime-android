package app.msime.android.net

import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class SocketPeer(private val socket: Socket, private val output: OutputStream) {
    fun send(payload: ByteArray) = frame(0x82, payload)

    fun close() = frame(0x88, byteArrayOf(0x03, 0xE8.toByte()))

    fun drop() = socket.close()

    private fun frame(first: Int, payload: ByteArray) {
        val head = if (payload.size < 126) {
            byteArrayOf(first.toByte(), payload.size.toByte())
        } else {
            byteArrayOf(first.toByte(), 126, (payload.size shr 8).toByte(), payload.size.toByte())
        }
        synchronized(output) {
            output.write(head + payload)
            output.flush()
        }
    }
}

class FakeSocketServer(
    private val status: Int = 101,
    private val onMessage: (SocketPeer, ByteArray) -> Unit = { _, _ -> }
) : Closeable {
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val sockets = mutableListOf<Socket>()
    val handshakes = LinkedBlockingQueue<Map<String, String>>()
    val messages = LinkedBlockingQueue<ByteArray>()
    val closed = LinkedBlockingQueue<Unit>()
    val url: String get() = "ws://127.0.0.1:${server.localPort}/api"

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (e: IOException) {
                    break
                }
                synchronized(sockets) { sockets.add(socket) }
                thread(isDaemon = true) { serve(socket) }
            }
        }
    }

    private fun serve(socket: Socket) {
        try {
            val input = DataInputStream(socket.getInputStream())
            val headers = mutableMapOf<String, String>()
            generateSequence { line(input) }.takeWhile { it.isNotEmpty() }.toList().drop(1).forEach {
                headers[it.substringBefore(':').lowercase()] = it.substringAfter(':').trim()
            }
            handshakes.add(headers)
            val output = socket.getOutputStream()
            if (status != 101) {
                output.write("HTTP/1.1 $status X\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                output.flush()
                return
            }
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest(
                    (headers.getValue("sec-websocket-key") + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray()
                )
            )
            output.write(
                (
                    "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n" +
                        "Sec-WebSocket-Accept: $accept\r\n\r\n"
                    ).toByteArray()
            )
            output.flush()
            relay(input, SocketPeer(socket, output))
        } catch (ignored: IOException) {
        } finally {
            closed.add(Unit)
            socket.close()
        }
    }

    private fun relay(input: DataInputStream, peer: SocketPeer) {
        while (true) {
            val opcode = input.readUnsignedByte() and 0x0F
            val second = input.readUnsignedByte()
            val length = when (val short = second and 0x7F) {
                126 -> input.readUnsignedShort()
                127 -> input.readLong().toInt()
                else -> short
            }
            val mask = ByteArray(4).also(input::readFully)
            val payload = ByteArray(length).also(input::readFully)
            for (index in payload.indices) {
                payload[index] = (payload[index].toInt() xor mask[index % 4].toInt()).toByte()
            }
            if (opcode == 8) return
            if (opcode == 2) {
                messages.add(payload)
                onMessage(peer, payload)
            }
        }
    }

    private fun line(input: DataInputStream): String {
        val text = StringBuilder()
        while (true) {
            val next = input.read()
            if (next == -1 || next == '\n'.code) return text.toString().trimEnd('\r')
            text.append(next.toChar())
        }
    }

    fun nextMessage(): ByteArray = requireNotNull(messages.poll(5, TimeUnit.SECONDS)) { "no message" }

    override fun close() {
        server.close()
        synchronized(sockets) { sockets.forEach { it.close() } }
    }
}
