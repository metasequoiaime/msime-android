package app.msime.android.services

import android.os.Looper
import app.msime.android.credentials.CredentialStore
import app.msime.android.credentials.CredentialVault
import app.msime.android.credentials.softwareCipher
import app.msime.android.data.dataExecutor
import app.msime.android.net.FakeServer
import app.msime.android.net.NetBody
import app.msime.android.net.NetClient
import app.msime.android.net.NetFeature
import app.msime.android.net.NetRequest
import app.msime.android.net.request
import app.msime.android.settings.SettingKeys
import app.msime.android.settings.SettingsStore
import java.io.File
import java.net.ServerSocket
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticNetLogTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val settings by lazy { SettingsStore(context) }
    private val client by lazy {
        NetClient(
            settings,
            { _, _ -> null },
            { it.run() },
            DiagnosticNetLog.of(context),
            credentials = CredentialVault(
                CredentialStore(File(context.noBackupFilesDir, "credentials"), softwareCipher())
            )
        )
    }

    @Before
    fun switchOn() = settings.setBool(SettingKeys.GeneralDiagnosticLog.STORAGE, true)

    private fun log(): String {
        val written = CountDownLatch(1)
        dataExecutor.execute { written.countDown() }
        check(written.await(10, TimeUnit.SECONDS))
        return File(context.noBackupFilesDir, "diagnostics").listFiles().orEmpty().joinToString("") { it.readText() }
    }

    private fun logOfRequests(build: (String) -> NetRequest): String {
        FakeServer { it.respond(200, "MARKREPLY", listOf("x-note: MARKHEADERREPLY")) }
            .use { client.execute(build(it.url)) }
        FakeServer { it.respond(500, "MARKERROR") }.use { client.execute(build(it.url)) }
        val closed = ServerSocket(0).use { it.localPort }
        client.execute(build("http://127.0.0.1:$closed"))
        val text = log()
        assertEquals(text, 3, Regex("net request cloud test 127\\.0\\.0\\.1 status=").findAll(text).count())
        return text
    }

    private fun assertAbsent(text: String, vararg secrets: String) {
        for (secret in secrets) assertFalse("$secret in $text", secret in text)
    }

    @Test
    fun keysNeverReachTheLog() {
        val text = logOfRequests { url ->
            request(
                url.replace("://", "://user:MARKPASSWORD@") + "/v1?key=MARKKEY",
                headers = listOf("Authorization" to "Bearer MARKTOKEN", "x-api-key" to "MARKAPIKEY")
            )
        }
        assertAbsent(text, "MARKPASSWORD", "MARKKEY", "MARKTOKEN", "MARKAPIKEY")
    }

    @Test
    fun whatTheUserTypedNeverReachesTheLog() {
        val pinyin = "nihaomarker"
        val words = "用户打的字"
        val encoded = URLEncoder.encode(words, "UTF-8")
        val text = logOfRequests {
            request(
                "$it/request?text=$pinyin&context=$encoded",
                method = "POST",
                body = NetBody.Bytes("""{"input":"$words"}""".toByteArray(), "application/json")
            )
        }
        assertAbsent(text, pinyin, words, encoded)
    }

    @Test
    fun theConnectionTestLogsThroughTheSameRoute() {
        FakeServer { it.respond(503) }.use { server ->
            val done = CountDownLatch(1)
            ConnectionTester(context).test(connectionTestRequest(NetFeature.AI, "deepseek", endpoint(server.url))) {
                done.countDown()
            }
            var waited = 0
            while (!done.await(20, TimeUnit.MILLISECONDS) && waited++ < 500) shadowOf(Looper.getMainLooper()).idle()
        }
        val text = log()
        assertTrue(text, "net request ai deepseek 127.0.0.1 status=503 rejected" in text)
    }

    private fun endpoint(url: String) = requireNotNull(app.msime.android.net.Endpoint.userSupplied(url))
}
