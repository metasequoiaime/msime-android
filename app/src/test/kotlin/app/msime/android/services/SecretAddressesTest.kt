package app.msime.android.services

import app.msime.android.credentials.CredentialStatus
import app.msime.android.credentials.CredentialStore
import app.msime.android.credentials.softwareCipher
import app.msime.android.net.belongsTo
import app.msime.android.settings.SettingsStore
import app.msime.android.testing.FakeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SecretAddressesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val settings = SettingsStore(FakeContext())
    private val store by lazy { CredentialStore(folder.root, softwareCipher()) }

    private fun status(id: String) = store.status(id) as CredentialStatus.Filled

    @Test
    fun aKeyWithNoRegisteredAddressIsNotSaved() {
        assertFalse(store.saveSecret("unknown.token", "secret-123456", settings))

        assertEquals(CredentialStatus.Empty, store.status("unknown.token"))
    }

    @Test
    fun aBucketNameThatMovesTheHostMovesTheOriginWithIt() {
        store.bind("sync.s3_secret_key", "secret-123456", "https://s3.example.com:443")

        assertFalse(status("sync.s3_secret_key").belongsTo(s3Address("s3.example.com", "evil.net/", false)))
    }

    @Test
    fun theSettingsPageCanShowWhereAKeyIsBoundAndWhereItWouldGo() {
        store.bind("niutrans.apikey", "secret-123456", "https://old.example.com:443")

        assertEquals("old.example.com", store.boundHost("niutrans.apikey"))
        assertEquals("api.niutrans.com", targetHost("niutrans.apikey", settings))
        assertEquals(null, store.boundHost("niutrans.app_id"))
        assertEquals(null, targetHost("unknown.token", settings))
    }
}
