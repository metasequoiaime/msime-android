/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package app.msime.android.credentials

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.test.InstrumentationTestCase
import java.io.File
import java.security.KeyStore
import javax.crypto.KeyGenerator

class KeystoreCredentialTest : InstrumentationTestCase() {
    private val directory by lazy { File(instrumentation.targetContext.noBackupFilesDir, "credential-test") }

    private fun store() = CredentialStore(directory, KeystoreCipher())

    private fun CredentialStore.value(id: String): String? = (revealForTransport(id, HOME) as? Revealed.Value)?.value

    private fun removeKey() = KeyStore.getInstance(PROVIDER).apply { load(null) }.deleteEntry(ALIAS)

    override fun setUp() {
        super.setUp()
        directory.deleteRecursively()
        removeKey()
    }

    override fun tearDown() {
        directory.deleteRecursively()
        removeKey()
        super.tearDown()
    }

    fun testAStoredSecretIsReadBackByObjectsBuiltAfresh() {
        assertTrue(store().bind("a", SECRET, HOME))

        assertEquals(SECRET, store().value("a"))
    }

    fun testTheFileHoldsNeitherTheSecretNorItsAddress() {
        assertTrue(store().bind("a", SECRET, HOME))

        val bytes = String(File(directory, "a").readBytes(), Charsets.ISO_8859_1)

        assertFalse(bytes.contains(SECRET))
        assertFalse(bytes.contains(HOME))
    }

    fun testAFileMovedToAnotherIdentifierDoesNotOpen() {
        assertTrue(store().bind("a", SECRET, HOME))
        File(directory, "a").copyTo(File(directory, "b"))

        assertEquals(CredentialStatus.Unreadable, store().status("b"))
        assertNull(store().value("b"))
    }

    fun testFillingInAgainWorksWhenTheAliasHoldsAKeyThatCannotEncrypt() {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        generator.generateKey()

        assertTrue(store().bind("a", SECRET, HOME))
        assertEquals(SECRET, store().value("a"))
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "msime_credentials"
        const val HOME = "https://api.example.com:443"
        const val SECRET = "sk-device-check-0123456789"
    }
}
