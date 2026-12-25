package app.msime.android.settings

import app.msime.android.testing.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkSettingsTest {
    private val context = FakeContext()
    private val store = SettingsStore(context)

    @Test
    fun proxyDefaultsToTheSystemAndAnEmptyServer() {
        assertEquals("system", store.proxyMode())
        assertEquals("", store.proxyServer())
    }

    @Test
    fun rejectedProxyAddressesLeaveTheStoredValue() {
        store.setProxyServer("keep:1")
        val rejected = listOf(
            "socks5://127.0.0.1:1080", "https://host:443", "127.0.0.1", "user:pw@host:80", "host:0",
            "host:65536", "host:", ":80", "host:80/path", "ho st:80", "::1:7890", "[abc]:80", "[::1]", "主机:80"
        )
        for (input in rejected) {
            assertFalse(input, store.setProxyServer(input))
            assertNull(input, ProxyAddress.parse(input))
        }
        assertEquals("keep:1", store.proxyServer())
    }
}
