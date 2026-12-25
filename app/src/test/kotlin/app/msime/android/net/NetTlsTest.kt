package app.msime.android.net

import java.io.File
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NetTlsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val password = "changeit".toCharArray()

    private fun selfSigned(san: String): KeyStore {
        val file = File(folder.root, "${san.hashCode()}.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val process = ProcessBuilder(
            keytool, "-genkeypair", "-alias", "server", "-keyalg", "EC", "-validity", "2", "-dname", "CN=test",
            "-ext", "SAN=$san", "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "changeit"
        ).redirectErrorStream(true).start()
        process.inputStream.readBytes()
        check(process.waitFor() == 0)
        return KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
    }

    private fun serverContext(keys: KeyStore): SSLContext {
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        managers.init(keys, password)
        return SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
    }

    private fun installed(keys: KeyStore): KeyStore = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null)
        setCertificateEntry("user:1", keys.getCertificate("server"))
    }

    @Test
    fun anUntrustedCertificateIsUnreachableAndNotRetried() {
        val keys = selfSigned("ip:127.0.0.1")
        val harness = Harness(userCertificates = { installed(selfSigned("dns:unrelated.example")) })
        FakeServer(serverContext(keys)) { it.respond(200) }.use { server ->
            for (feature in listOf(NetFeature.AI, NetFeature.SYNC)) {
                val failure = harness.client.execute(
                    request(server.url, feature = feature, retryDelaysMillis = listOf(10L, 10L))
                ).failure()
                assertEquals(FailureKind.UNREACHABLE, failure.kind)
            }
            assertEquals(2, server.connections.get())
        }
    }

    @Test
    fun onlySyncTrustsCertificatesTheUserInstalled() {
        val keys = selfSigned("ip:127.0.0.1")
        val harness = Harness(userCertificates = { installed(keys) })
        FakeServer(serverContext(keys)) { it.respond(200) }.use { server ->
            assertEquals(200, harness.client.execute(request(server.url, feature = NetFeature.SYNC)).success().status)
            for (feature in NetFeature.entries - NetFeature.SYNC) {
                assertEquals(
                    FailureKind.UNREACHABLE,
                    harness.client.execute(request(server.url, feature = feature)).failure().kind
                )
            }
            assertEquals(1, server.requests.size)
        }
    }

    @Test
    fun syncStillChecksTheHostName() {
        val keys = selfSigned("dns:other.example")
        val harness = Harness(userCertificates = { installed(keys) })
        FakeServer(serverContext(keys)) { it.respond(200) }.use { server ->
            val result = harness.client.execute(
                request(server.url, feature = NetFeature.SYNC, retryDelaysMillis = listOf(10L))
            )
            assertEquals(FailureKind.UNREACHABLE, result.failure().kind)
            assertEquals(0, server.requests.size)
            assertEquals(1, server.connections.get())
        }
    }

    @Test
    fun aSystemTrustStoreThatCannotBeReadFailsTheRequestInsteadOfThrowing() {
        val harness = Harness(userCertificates = { throw java.security.KeyStoreException("no store") })
        FakeServer(serverContext(selfSigned("ip:127.0.0.1"))) { it.respond(200) }.use { server ->
            val result = harness.client.execute(request(server.url, feature = NetFeature.SYNC))
            assertEquals(FailureKind.UNREACHABLE, result.failure().kind)
            assertEquals(0, server.connections.get())
        }
    }
}
