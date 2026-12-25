package app.msime.android.net

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetSocketTest {
    private val net = Harness()

    @Test
    fun cancellingInputDropsTheConnectionSilently() {
        FakeSocketServer().use { server ->
            open(server).send(byteArrayOf(1))
            server.nextMessage()
            net.client.cancelInput()
            assertNotNull(server.closed.poll(5, TimeUnit.SECONDS))
            assertNull(events.queue.poll(300, TimeUnit.MILLISECONDS))
        }
    }

    private class Events : NetSocketListener {
        val queue = LinkedBlockingQueue<Any>()

        override fun message(bytes: ByteArray) {
            queue.add(bytes)
        }

        override fun closed() {
            queue.add("closed")
        }

        override fun failed(result: NetResult) {
            queue.add(result)
        }

        fun next(): Any = requireNotNull(queue.poll(5, TimeUnit.SECONDS)) { "no socket event" }
    }

    private val events = Events()

    private fun open(server: FakeSocketServer, headers: List<Pair<String, String>> = emptyList()) = net.client.open(
        request(server.url.replaceFirst("ws://", "http://"), NetFeature.VOICE, headers = headers),
        events
    )

    @Test
    fun messagesSentAtOnceArriveInOrderAndAnswersComeBack() {
        FakeSocketServer { peer, bytes -> peer.send(bytes) }.use { server ->
            val socket = open(server, listOf("X-Api-Key" to "k"))
            socket.send(byteArrayOf(1))
            socket.send(byteArrayOf(2))
            assertArrayEquals(byteArrayOf(1), events.next() as ByteArray)
            assertArrayEquals(byteArrayOf(2), events.next() as ByteArray)
            assertEquals("k", server.handshakes.peek()?.get("x-api-key"))
            socket.close()
            assertNotNull(server.closed.poll(5, TimeUnit.SECONDS))
            assertNull(events.queue.poll(200, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun aDroppedConnectionIsAFailure() {
        FakeSocketServer { peer, _ -> peer.drop() }.use { server ->
            open(server).send(byteArrayOf(1))
            assertEquals(FailureKind.UNREACHABLE, (events.next() as NetResult.Failure).kind)
        }
    }

    @Test
    fun theGateStopsTheConnectionBeforeItIsMade() {
        net.refusal = NetRefusal.SENSITIVE_INPUT
        FakeSocketServer().use { server ->
            open(server)
            assertEquals(NetRefusal.SENSITIVE_INPUT, (events.next() as NetResult.Refused).reason)
            assertNull(server.handshakes.poll(200, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun aGateThatClosesLaterWithholdsTheAnswer() {
        net.direct = false
        FakeSocketServer { peer, bytes -> peer.send(bytes) }.use { server ->
            open(server).send(byteArrayOf(1))
            val delivery = net.awaitPending()
            net.refusal = NetRefusal.SENSITIVE_INPUT
            delivery.run()
            assertTrue(events.next() is NetResult.Refused)
            assertNotNull(server.closed.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun theLogNamesOnlyTheHost() {
        FakeSocketServer { peer, _ -> peer.close() }.use { server ->
            open(server, listOf("X-Api-Key" to "secret-token")).send("words".toByteArray())
            events.next()
            assertTrue(net.log.isNotEmpty())
            assertTrue(net.log.none { "secret-token" in it || "words" in it || "/api" in it })
        }
    }
}
