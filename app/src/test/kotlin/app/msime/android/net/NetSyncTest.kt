package app.msime.android.net

import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val harness = Harness()
    private val delays = listOf(20L, 40L)

    private fun sync(url: String, method: String = "GET", retry: List<Long> = delays) =
        request(url, feature = NetFeature.SYNC, method = method, retryDelaysMillis = retry)

    @Test
    fun serverErrorsAndThrottlingAreRetriedUntilTheyStop() {
        for (status in listOf(500, 503, 429)) {
            val count = AtomicInteger()
            FakeServer { it.respond(if (count.incrementAndGet() < 3) status else 200) }.use { server ->
                assertEquals(200, harness.client.execute(sync(server.url)).success().status)
                assertEquals(3, server.requests.size)
            }
        }
    }

    @Test
    fun retriesStopAfterTheGivenDelaysAndReportTheLastFailure() {
        FakeServer { it.respond(502) }.use { server ->
            val started = System.nanoTime()
            assertEquals(502, harness.client.execute(sync(server.url)).failure().status)
            assertEquals(3, server.requests.size)
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) >= 60)
        }
    }

    @Test
    fun otherStatusesAreNotRetried() {
        for (status in listOf(401, 404, 409, 301)) {
            FakeServer { it.respond(status) }.use { server ->
                assertEquals(status, harness.client.execute(sync(server.url)).failure().status)
                assertEquals(1, server.requests.size)
            }
        }
    }

    @Test
    fun aBrokenOrRejectedDownloadLeavesTheTargetAlone() {
        val target = folder.newFile("snapshot.zip").apply { writeText("old") }
        FakeServer {
            it.head(200, listOf("Content-Length: 100"))
            it.write("half")
        }.use { server ->
            harness.client.execute(request(server.url, feature = NetFeature.SYNC, saveTo = target)).failure()
        }
        FakeServer { it.respond(404, "<Error><Code>NoSuchKey</Code></Error>") }.use { server ->
            val failure = harness.client
                .execute(request(server.url, feature = NetFeature.SYNC, saveTo = target)).failure()
            assertEquals("NoSuchKey", failure.code)
        }
        assertEquals("old", target.readText())
        assertEquals(listOf("snapshot.zip"), folder.root.list()?.toList())
    }

    @Test
    fun aTransferSlowerThanTheStallRuleIsCutOff() {
        FakeServer {
            it.head(200, listOf("Content-Length: 1000000"))
            repeat(200) { _ ->
                it.write("x")
                Thread.sleep(20)
            }
        }.use { server ->
            val timeouts = NetTimeouts(2_000, 2_000, null, Stall(windowMillis = 300, minimumBytes = 1_000))
            val failure = harness.client
                .execute(request(server.url, feature = NetFeature.SYNC, timeouts = timeouts)).failure()
            assertEquals(FailureKind.TIMEOUT, failure.kind)
        }
    }

    @Test
    fun anUploadTheServerAbandonsIsNeverASuccess() {
        val file = folder.newFile().apply { writeBytes(ByteArray(32 shl 20)) }
        java.net.ServerSocket(0).use { early ->
            Thread {
                early.accept().use { peer ->
                    peer.getInputStream().read(ByteArray(1024))
                    peer.getOutputStream().write("HTTP/1.1 200 X\r\nContent-Length: 0\r\n\r\n".toByteArray())
                    peer.getOutputStream().flush()
                    peer.shutdownOutput()
                    Thread.sleep(200)
                }
            }.start()
            val result = harness.client.execute(
                request(
                    "http://127.0.0.1:${early.localPort}",
                    feature = NetFeature.SYNC,
                    method = "PUT",
                    body = NetBody.FromFile(file, null)
                )
            )
            assertFalse(result is NetResult.Success)
        }
    }
}
