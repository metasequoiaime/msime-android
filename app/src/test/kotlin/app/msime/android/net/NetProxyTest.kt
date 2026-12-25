package app.msime.android.net

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class NetProxyTest {
    private val harness = Harness()
    private val original: ProxySelector? = ProxySelector.getDefault()

    @After
    fun restore() = ProxySelector.setDefault(original)

    private fun systemProxy(port: Int) = ProxySelector.setDefault(object : ProxySelector() {
        override fun select(uri: URI): List<Proxy> =
            listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", port)))

        override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
    })

    private fun fetch(url: String) = harness.client.execute(request(url))

    private fun body(url: String) = String(fetch(url).success().body)

    @Test
    fun customProxyIsReadForEveryRequest() {
        FakeServer { it.respond(200, "one") }.use { first ->
            FakeServer { it.respond(200, "two") }.use { second ->
                harness.settings.setProxyMode("custom")
                harness.settings.setProxyServer("127.0.0.1:${first.port}")
                assertEquals("one", body("http://service.invalid/path"))
                harness.settings.setProxyServer("http://127.0.0.1:${second.port}/")
                assertEquals("two", body("http://service.invalid/path"))
                assertEquals("http://service.invalid/path", first.requests.single().target)
            }
        }
    }

    @Test
    fun localTargetsAreAlwaysReachedDirectly() {
        FakeServer { it.respond(200, "proxy") }.use { proxy ->
            FakeServer { it.respond(200, "direct") }.use { local ->
                systemProxy(proxy.port)
                assertEquals("direct", body("http://127.0.0.1:${local.port}/"))
                assertEquals("direct", body("http://localhost:${local.port}/"))
                harness.settings.setProxyMode("custom")
                harness.settings.setProxyServer("127.0.0.1:${proxy.port}")
                assertEquals("direct", body("http://127.0.0.1:${local.port}/"))
                assertEquals("direct", body("http://localhost:${local.port}/"))
                assertEquals(0, proxy.connections.get())
            }
        }
    }

    @Test
    fun systemModeFollowsTheSystemSelectorAndNoneIgnoresIt() {
        FakeServer { it.respond(200, "proxied") }.use { proxy ->
            systemProxy(proxy.port)
            assertEquals("proxied", body("http://service.invalid/"))
            harness.settings.setProxyMode("none")
            assertEquals(FailureKind.UNREACHABLE, fetch("http://service.invalid/").failure().kind)
            assertEquals(1, proxy.requests.size)
        }
    }

    @Test
    fun customWithoutAnAddressBehavesAsSystem() {
        FakeServer { it.respond(200, "proxied") }.use { proxy ->
            systemProxy(proxy.port)
            harness.settings.setProxyMode("custom")
            assertEquals("proxied", body("http://service.invalid/"))
        }
    }
}
