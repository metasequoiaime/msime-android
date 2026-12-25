/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.credentials

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

sealed interface CredentialStatus {
    object Empty : CredentialStatus

    object Unreadable : CredentialStatus

    data class Filled(val lastFour: String, val origin: String?) : CredentialStatus {
        fun boundTo(requested: String?): Boolean = origin != null && origin == requested
    }
}

interface CredentialEditor {
    fun status(id: String): CredentialStatus

    fun bind(id: String, value: String, origin: String): Boolean

    fun rebind(id: String, origin: String): Boolean

    fun clear(id: String)

    companion object {
        fun open(context: Context): CredentialEditor = keystoreStore(context).editor()
    }
}

sealed interface Revealed {
    class Value(val value: String) : Revealed {
        override fun toString() = "Value"
    }

    object Absent : Revealed

    object OtherOrigin : Revealed
}

fun interface TransportSecrets {
    fun revealForTransport(id: String, origin: String): Revealed
}

class CredentialVault(private val store: CredentialStore) {
    val transportSecrets: TransportSecrets get() = store

    companion object {
        fun open(context: Context): CredentialVault = CredentialVault(keystoreStore(context))
    }
}

class CredentialStore(private val directory: File, private val cipher: SecretCipher) :
    CredentialEditor,
    TransportSecrets {
    fun editor(): CredentialEditor = object : CredentialEditor by this {}

    @Synchronized
    override fun bind(id: String, value: String, origin: String): Boolean {
        val target = file(id)
        val plain = value.trim()
        if (plain.isEmpty()) {
            clear(id)
            return !target.exists()
        }
        require(origin.isNotEmpty() && SEPARATOR !in origin) { "invalid credential origin" }
        val pending = File(directory, ".$id.tmp")
        return try {
            val sealed = cipher.seal("$origin$SEPARATOR$plain".toByteArray(), id.toByteArray())
            directory.mkdirs()
            pending.writeBytes(sealed)
            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            true
        } catch (e: Exception) {
            false
        } finally {
            pending.delete()
        }
    }

    @Synchronized
    override fun rebind(id: String, origin: String): Boolean {
        val stored = read(id) ?: return false
        return bind(id, stored.value, origin)
    }

    @Synchronized
    override fun revealForTransport(id: String, origin: String): Revealed {
        val stored = read(id) ?: return Revealed.Absent
        return if (stored.origin == origin) Revealed.Value(stored.value) else Revealed.OtherOrigin
    }

    @Synchronized
    override fun status(id: String): CredentialStatus {
        if (!file(id).exists()) return CredentialStatus.Empty
        val stored = read(id) ?: return CredentialStatus.Unreadable
        val lastFour = if (stored.value.length > SHOWN) stored.value.takeLast(SHOWN) else ""
        return CredentialStatus.Filled(lastFour, stored.origin)
    }

    private class Stored(val origin: String?, val value: String)

    private fun read(id: String): Stored? {
        val source = file(id)
        if (!source.exists()) return null
        return try {
            val plain = String(cipher.open(source.readBytes(), id.toByteArray()), Charsets.UTF_8)
            val split = plain.indexOf(SEPARATOR)
            val value = plain.substring(split + 1).trim()
            if (value.isEmpty()) null else Stored(if (split < 0) null else plain.substring(0, split), value)
        } catch (e: Exception) {
            null
        }
    }

    @Synchronized
    override fun clear(id: String) {
        file(id).delete()
    }

    private fun file(id: String): File {
        require(ID.matches(id)) { "invalid credential id" }
        return File(directory, id)
    }

    companion object {
        private const val SHOWN = 4
        private const val SEPARATOR = '\n'
        private val ID = Regex("[a-z0-9_][a-z0-9_.-]*")

        fun directory(context: Context): File = File(context.noBackupFilesDir, "credentials")
    }
}

private fun keystoreStore(context: Context): CredentialStore =
    CredentialStore(CredentialStore.directory(context.applicationContext), KeystoreCipher())
