package app.msime.android.net

import app.msime.android.credentials.CredentialStatus
import app.msime.android.credentials.CredentialStore
import app.msime.android.credentials.softwareCipher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val SECRET = "sk-origin-marker-7Qx"
private const val KEY = "service.token"

@RunWith(RobolectricTestRunner::class)
class CredentialOriginTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store by lazy { CredentialStore(folder.newFolder("credentials"), softwareCipher()) }
    private val net by lazy { Harness(credentials = store) }
    private val servers = mutableListOf<FakeServer>()

    @After
    fun close() = servers.forEach { it.close() }

    private fun server(handler: (Exchange) -> Unit = { it.respond(200, "ok") }) =
        FakeServer(handler = handler).also { servers.add(it) }

    private val bearer = SecretUse(listOf(KEY)) { values ->
        Attachment(headers = listOfNotNull(values[0]?.let { "Authorization" to "Bearer $it" }))
    }

    private fun send(url: String, secrets: SecretUse = bearer) = net.sendAndWait(request(url, secrets = secrets))

    private fun assertRefused(result: NetResult) {
        assertEquals(FailureKind.CREDENTIAL_ORIGIN, result.failure().kind)
    }

    private fun assertNoLeak() {
        for (server in servers) {
            assertTrue(server.requests.none { seen -> SECRET in seen.headers.values.joinToString() })
        }
        assertTrue(net.log.none { SECRET in it })
    }

    @Test
    fun anotherHostGetsNothing() {
        val home = server()
        store.save(KEY, SECRET, home.url)

        assertRefused(send("http://localhost:${home.port}"))

        assertEquals(0, home.connections.get())
        assertNoLeak()
    }

    @Test
    fun droppingFromHttpsToHttpSendsNothing() {
        val home = server()
        store.save(KEY, SECRET, "https://127.0.0.1:${home.port}")

        assertRefused(send(home.url))

        assertEquals(0, home.connections.get())
    }

    @Test
    fun aRedirectToAnotherOriginIsNotFollowed() {
        val other = server()
        val home = server { it.respond(302, "", listOf("Location: ${other.url}/steal")) }
        store.save(KEY, SECRET, home.url)

        assertEquals(302, send(home.url).failure().status)

        assertEquals(0, other.connections.get())
    }

    @Test
    fun anAddressOverwrittenInTheSettingsNeverReceivesTheKey() {
        val home = server()
        val other = server()
        net.settings.setString("service.endpoint", home.url)
        store.save(KEY, SECRET, home.url)

        net.settings.setString("service.endpoint", other.url)
        assertRefused(send(net.settings.getString("service.endpoint", null)!!))

        assertEquals(0, other.connections.get())
        assertNoLeak()
    }

    @Test
    fun oneKeyBoundElsewhereStopsTheWholeRequest() {
        val home = server()
        val other = server()
        store.save("id.a", "aaaa-$SECRET", other.url)
        store.save("id.b", "bbbb-$SECRET", home.url)

        assertRefused(send(home.url, SecretUse(listOf("id.b", "id.a")) { Attachment() }))

        assertEquals(0, home.connections.get())
    }

    @Test
    fun aCustomProxyNeverSeesAKeySentOverCleartext() {
        val proxy = server()
        store.save(KEY, SECRET, "http://ime.invalid")
        net.settings.setProxyMode("custom")
        net.settings.setProxyServer("127.0.0.1:${proxy.port}")

        send("http://ime.invalid/v1")

        assertEquals(0, proxy.connections.get())
    }

    @Test
    fun aClientGivenNoVaultSendsNothingThatNeedsAKey() {
        val home = server()
        val keyless = NetClient(net.settings, { _, _ -> null }, { it.run() }, { }, credentials = null)

        val refused = keyless.execute(request(home.url, secrets = bearer)).failure()

        assertEquals(FailureKind.CREDENTIAL_MISSING, refused.kind)
        keyless.execute(request(home.url)).success()

        assertEquals(1, home.requests.size)
    }

    @Test
    fun aWebSocketHandshakeDoesNotFollowARedirect() {
        FakeSocketServer().use { other ->
            val target = other.url.replaceFirst("ws://", "http://")
            val home = server { it.respond(302, "", listOf("Location: $target")) }
            store.save(KEY, SECRET, home.url)
            val events = Events()

            net.client.open(request(home.url, NetFeature.VOICE, secrets = bearer), events)

            assertEquals(302, (events.next() as NetResult).failure().status)
            assertNull(other.handshakes.poll(300, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun reconfirmingTheAddressReleasesTheKeyThere() {
        val home = server()
        val moved = server()
        store.save(KEY, SECRET, home.url)

        assertTrue(store.confirm(KEY, moved.url))
        send(moved.url).success()
        assertRefused(send(home.url))
    }

    @Test
    fun theSettingsPageCanTellThatTheAddressMoved() {
        store.save(KEY, SECRET, "https://api.example.com/v1")
        val status = store.status(KEY) as CredentialStatus.Filled

        assertTrue(status.belongsTo("api.example.com/other"))
        assertTrue(status.belongsTo("https://API.example.com:443"))
        assertFalse(status.belongsTo("https://api.example.com:8443/v1"))
        assertFalse(status.belongsTo("http://api.example.com/v1"))
        assertFalse(status.belongsTo("https://api.example.com.evil.net/v1"))
        assertFalse(status.belongsTo("https://api.example.com@evil.net/v1"))
        assertFalse(status.belongsTo(""))
    }

    @Test
    fun aCustomProxyStillCarriesAKeyedHttpsRequestAsATunnel() {
        val proxy = server { it.respond(502, "") }
        store.save(KEY, SECRET, "https://ime.invalid")
        net.settings.setProxyMode("custom")
        net.settings.setProxyServer("127.0.0.1:${proxy.port}")

        send("https://ime.invalid/v1")

        val seen = proxy.requests.first()
        assertEquals("CONNECT", seen.method)
        assertNull(seen.headers["authorization"])
    }

    @Test
    fun theSignerCanDeclineToSend() {
        val home = server()

        val failure = send(home.url, SecretUse(listOf(KEY)) { null }).failure()

        assertEquals(FailureKind.CREDENTIAL_MISSING, failure.kind)
        assertEquals(0, home.connections.get())
    }

    @Test
    fun aWebSocketWhoseSignerDeclinesNeverConnects() {
        FakeSocketServer().use { home ->
            val events = Events()

            net.client.open(
                request(
                    home.url.replaceFirst("ws://", "http://"),
                    NetFeature.VOICE,
                    secrets = SecretUse(listOf(KEY)) { null }
                ),
                events
            )

            assertEquals(FailureKind.CREDENTIAL_MISSING, (events.next() as NetResult).failure().kind)
            assertNull(home.handshakes.poll(300, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun theShownHostTellsApartWhatTheOriginTellsApart() {
        assertEquals("api.example.com", hostOf("https://API.example.com:443/v1"))
        assertEquals("api.example.com:8443", hostOf("wss://api.example.com:8443"))
        assertEquals("http://api.example.com", hostOf("http://api.example.com/v1"))
        assertEquals("[::1]:9", hostOf("https://[::1]:9"))
        assertEquals("evil.net", hostOf("https://api.example.com@evil.net/v1"))
        assertNull(hostOf(""))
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

    private fun open(url: String, events: Events) = net.client.open(
        request(url.replaceFirst("ws://", "http://"), NetFeature.VOICE, secrets = bearer),
        events
    )

    @Test
    fun aWebSocketCarriesTheKeyOnlyToItsOrigin() {
        FakeSocketServer().use { home ->
            FakeSocketServer().use { other ->
                store.save(KEY, SECRET, home.url.replaceFirst("ws://", "http://"))
                val events = Events()

                open(other.url, events)
                assertRefused(events.next() as NetResult)
                assertNull(other.handshakes.poll(300, TimeUnit.MILLISECONDS))

                val socket = open(home.url, events)
                assertEquals("Bearer $SECRET", home.handshakes.poll(5, TimeUnit.SECONDS)?.get("authorization"))
                socket.close()
            }
        }
    }
}
