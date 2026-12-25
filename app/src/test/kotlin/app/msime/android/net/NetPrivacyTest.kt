package app.msime.android.net

import java.net.ServerSocket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetPrivacyTest {
    private val harness = Harness()
    private val markers = listOf("MARKPATH", "MARKQUERY", "MARKHEADER", "MARKBODY", "MARKREPLY", "MARKERROR")

    private fun marked(url: String) = request(
        "$url/MARKPATH?q=MARKQUERY",
        method = "POST",
        headers = listOf("Authorization" to "Bearer MARKHEADER"),
        body = NetBody.Bytes("MARKBODY".toByteArray(), "text/plain")
    )

    @Test
    fun noLogLineOrDescriptionCarriesWhatWasSentOrReceived() {
        val seen = mutableListOf<String>()
        fun run(target: NetRequest) {
            val result = harness.client.execute(target)
            seen += target.toString()
            seen += result.toString()
        }
        FakeServer { it.respond(200, "MARKREPLY", listOf("x-note: MARKREPLY")) }.use { run(marked(it.url)) }
        FakeServer { it.respond(500, "MARKERROR") }.use { run(marked(it.url)) }
        FakeServer {
            it.head(200, listOf("Content-Length: 99"))
            it.write("MARKREPLY")
        }.use { run(marked(it.url)) }
        FakeServer { it.respond(200, "MARKREPLY") }.use {
            run(request("${it.url}/MARKPATH", responseLimit = 1))
        }
        run(marked("http://127.0.0.1:${ServerSocket(0).use { s -> s.localPort }}"))
        assertEquals(5, harness.log.size)
        val everything = (harness.log + seen).joinToString("\n")
        for (marker in markers) assertFalse("$marker in $everything", everything.contains(marker))
    }

    @Test
    fun aRefusedRequestNeverOpensAConnection() {
        FakeServer { it.respond(200) }.use { server ->
            for (reason in NetRefusal.entries) {
                harness.refusal = reason
                for (feature in NetFeature.entries) {
                    assertEquals(
                        reason,
                        (harness.client.execute(request(server.url, feature = feature)) as NetResult.Refused).reason
                    )
                    assertTrue(harness.sendAndWait(request(server.url, feature = feature)) is NetResult.Refused)
                }
            }
            assertEquals(0, server.connections.get())
            assertTrue(harness.log.isEmpty())
        }
    }

    @Test
    fun aRefusalThatBeginsDuringFlightSilencesInputResponsesOnly() {
        FakeServer { it.respond(200) }.use { server ->
            harness.direct = false
            val delivered = LinkedBlockingQueue<NetFeature>()
            for (feature in listOf(NetFeature.AI, NetFeature.SYNC)) {
                harness.client.send(request(server.url, feature = feature)) { delivered.add(feature) }
            }
            val first = harness.awaitPending()
            val second = harness.awaitPending()
            harness.refusal = NetRefusal.SENSITIVE_INPUT
            first.run()
            second.run()
            assertEquals(NetFeature.SYNC, delivered.poll(1, TimeUnit.SECONDS))
            assertNull(delivered.poll())
        }
    }

    @Test
    fun aProviderNameThatIsNotAnIdentifierIsNotLogged() {
        FakeServer { it.respond(200) }.use { server ->
            harness.client.execute(
                NetRequest(NetFeature.AI, "MARK secret", requireNotNull(Endpoint.userSupplied(server.url)), quick)
            )
        }
        assertFalse(harness.log.single().contains("MARK"))
    }
}
