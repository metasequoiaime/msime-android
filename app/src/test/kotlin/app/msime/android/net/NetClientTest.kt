package app.msime.android.net

import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NetClientTest {
    private val harness = Harness()

    @Test
    fun successCarriesStatusHeadersAndBody() {
        FakeServer { it.respond(201, "你好", listOf("X-Thing: 1")) }.use { server ->
            val result = harness.sendAndWait(
                request(
                    "${server.url}/a?b=c",
                    method = "POST",
                    headers = listOf("Authorization" to "Bearer k"),
                    body = NetBody.Bytes("payload".toByteArray(), "application/json")
                )
            ).success()
            assertEquals(201, result.status)
            assertEquals("1", result.headers["x-thing"])
            assertEquals("你好", String(result.body))
            val seen = server.requests.single()
            assertEquals("POST", seen.method)
            assertEquals("/a?b=c", seen.target)
            assertEquals("Bearer k", seen.headers["authorization"])
            assertEquals("application/json", seen.headers["content-type"])
            assertEquals("payload", String(seen.body))
        }
    }

    @Test
    fun nonSuccessStatusIsRejectedWithoutKeepingTheBody() {
        FakeServer { it.respond(401, "错".repeat(200), listOf("x-amz-bucket-region: eu")) }.use { server ->
            val failure = harness.sendAndWait(request(server.url)).failure()
            assertEquals(FailureKind.REJECTED, failure.kind)
            assertEquals(401, failure.status)
            assertEquals("eu", failure.headers["x-amz-bucket-region"])
            assertNull(failure.code)
            assertFalse(failure.toString().contains("错"))
        }
    }

    @Test
    fun redirectsAreNotFollowedSoCredentialsStayOnTheNamedHost() {
        FakeServer { it.respond(200, "stolen") }.use { other ->
            FakeServer { it.respond(307, "", listOf("Location: ${other.url.replace("127.0.0.1", "localhost")}/x")) }
                .use { server ->
                    val failure = harness.sendAndWait(
                        request(server.url, headers = listOf("Authorization" to "Bearer k"))
                    ).failure()
                    assertEquals(FailureKind.REJECTED, failure.kind)
                    assertEquals(307, failure.status)
                    assertEquals(0, other.connections.get())
                }
        }
    }

    @Test
    fun refusedConnectionAndUnknownHostAreUnreachable() {
        val port = ServerSocket(0).use { it.localPort }
        assertEquals(FailureKind.UNREACHABLE, harness.sendAndWait(request("http://127.0.0.1:$port")).failure().kind)
        assertEquals(
            FailureKind.UNREACHABLE,
            harness.sendAndWait(request("http://no-such-host.invalid/")).failure().kind
        )
    }

    @Test
    fun silenceHitsTheIdleTimeout() {
        FakeServer { it.clientCloses(3_000) }.use { server ->
            val timeouts = NetTimeouts(connectMillis = 2_000, idleMillis = 200, totalMillis = null)
            val failure = harness.sendAndWait(request(server.url, timeouts = timeouts)).failure()
            assertEquals(FailureKind.TIMEOUT, failure.kind)
        }
    }

    @Test
    fun aTrickleHitsTheTotalTimeLimit() {
        FakeServer {
            it.head(200, listOf("Content-Length: 1000"))
            repeat(100) { _ ->
                it.write("x")
                Thread.sleep(50)
            }
        }.use { server ->
            val timeouts = NetTimeouts(connectMillis = 2_000, idleMillis = null, totalMillis = 400)
            val failure = harness.sendAndWait(request(server.url, timeouts = timeouts)).failure()
            assertEquals(FailureKind.TIMEOUT, failure.kind)
        }
    }

    @Test
    fun aBodyOverTheLimitIsTooLargeWhetherOrNotItIsDeclared() {
        FakeServer { it.respond(200, "x".repeat(11)) }.use { server ->
            assertEquals(
                FailureKind.TOO_LARGE,
                harness.sendAndWait(request(server.url, responseLimit = 10)).failure().kind
            )
            assertEquals(11, harness.sendAndWait(request(server.url, responseLimit = 11)).success().body.size)
        }
        FakeServer {
            it.head(200, listOf("Transfer-Encoding: chunked"))
            repeat(8) { _ -> it.write("4\r\nxxxx\r\n") }
            it.write("0\r\n\r\n")
        }.use { server ->
            assertEquals(
                FailureKind.TOO_LARGE,
                harness.sendAndWait(request(server.url, responseLimit = 10)).failure().kind
            )
        }
    }

    @Test
    fun cancellingDropsTheConnectionAndNeverCallsBack() {
        val dropped = CountDownLatch(1)
        FakeServer { if (it.clientCloses(4_000)) dropped.countDown() }.use { server ->
            val results = LinkedBlockingQueue<NetResult>()
            val call = harness.client.send(request(server.url)) { results.add(it) }
            assertTrue(server.awaitRequests(1))
            call.cancel()
            assertTrue(dropped.await(2, TimeUnit.SECONDS))
            assertNull(results.poll(300, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun cancelInputEndsOnlyRequestsThatBelongToAnInputField() {
        val release = CountDownLatch(1)
        FakeServer {
            release.await(4, TimeUnit.SECONDS)
            it.respond(200)
        }.use { server ->
            val results = LinkedBlockingQueue<NetFeature>()
            for (feature in NetFeature.entries) {
                harness.client.send(request("${server.url}/$feature", feature = feature)) { results.add(feature) }
            }
            assertTrue(server.awaitRequests(NetFeature.entries.size))
            harness.client.cancelInput()
            release.countDown()
            val delivered = listOfNotNull(results.poll(2, TimeUnit.SECONDS), results.poll(2, TimeUnit.SECONDS))
            assertEquals(setOf(NetFeature.SYNC, NetFeature.UPDATE), delivered.toSet())
            assertNull(results.poll(300, TimeUnit.MILLISECONDS))
        }
    }

    @Test
    fun builtInAddressesMustBeHttpsAndUserAddressesMayBeHttp() {
        assertNull(Endpoint.builtIn("http://example.com/"))
        assertEquals("example.com", Endpoint.builtIn("https://example.com/x")?.host)
        assertEquals("127.0.0.1", Endpoint.builtIn("http://127.0.0.1:8/x")?.host)
        assertEquals("lan.box", Endpoint.userSupplied("http://lan.box:11434/v1")?.host)
        assertEquals("https://api.example.com/v1", Endpoint.userSupplied(" api.example.com/v1 ")?.address)
        assertEquals("https://host.example:8443/", Endpoint.userSupplied("host.example:8443")?.address)
        assertNull(Endpoint.userSupplied("ftp://example.com/"))
        assertEquals("http://example.com/", Endpoint.userSupplied("ws://example.com/")?.address)
        assertEquals("https://example.com/", Endpoint.userSupplied("WSS://example.com/")?.address)
        assertNull(Endpoint.builtIn("ws://example.com/"))
        assertNull(Endpoint.userSupplied("  "))
        assertNull(Endpoint.userSupplied("http://"))
    }

    @Test
    fun anUnsendableHeaderFailsWithoutRepeatingItsValue() {
        FakeServer { it.respond(200) }.use { server ->
            val failure = harness.sendAndWait(
                request(server.url, headers = listOf("x-api-key" to "SECRET\nSECRET密"))
            ).failure()
            assertEquals(FailureKind.UNREACHABLE, failure.kind)
            assertNull(failure.code)
            assertEquals(0, server.connections.get())
            assertFalse(harness.log.joinToString().contains("SECRET"))
        }
    }

    @Test
    fun cancelAllEndsEverything() {
        FakeServer { it.clientCloses(4_000) }.use { server ->
            val results = LinkedBlockingQueue<NetResult>()
            harness.client.send(request(server.url, feature = NetFeature.SYNC)) { results.add(it) }
            harness.client.send(request(server.url)) { results.add(it) }
            assertTrue(server.awaitRequests(2))
            harness.client.cancelAll()
            assertNull(results.poll(500, TimeUnit.MILLISECONDS))
        }
    }
}
