/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2025-2026 msime-android contributors
 */
package app.msime.android.credentials

import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.UnrecoverableKeyException
import javax.crypto.Cipher
import javax.crypto.IllegalBlockSizeException
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SecretCipher {
    fun seal(plain: ByteArray, context: ByteArray): ByteArray

    fun open(sealed: ByteArray, context: ByteArray): ByteArray
}

abstract class AesGcmCipher : SecretCipher {
    abstract fun sealingKey(): SecretKey

    abstract fun openingKey(): SecretKey

    open fun discardKey() {}

    override fun seal(plain: ByteArray, context: ByteArray): ByteArray = try {
        sealWithCurrentKey(plain, context)
    } catch (e: GeneralSecurityException) {
        if (!e.meansTheKeyIsBroken()) throw e
        discardKey()
        sealWithCurrentKey(plain, context)
    }

    private fun GeneralSecurityException.meansTheKeyIsBroken() =
        this is UnrecoverableKeyException || this is InvalidKeyException || this is IllegalBlockSizeException

    private fun sealWithCurrentKey(plain: ByteArray, context: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, sealingKey())
        cipher.updateAAD(context)
        val vector = cipher.iv
        return byteArrayOf(FORMAT, vector.size.toByte()) + vector + cipher.doFinal(plain)
    }

    override fun open(sealed: ByteArray, context: ByteArray): ByteArray {
        require(sealed.size > HEADER && sealed[0] == FORMAT)
        val body = HEADER + sealed[1]
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, openingKey(), GCMParameterSpec(TAG_BITS, sealed, HEADER, sealed[1].toInt()))
        cipher.updateAAD(context)
        return cipher.doFinal(sealed, body, sealed.size - body)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val FORMAT: Byte = 1
        const val HEADER = 2
        const val TAG_BITS = 128
    }
}
