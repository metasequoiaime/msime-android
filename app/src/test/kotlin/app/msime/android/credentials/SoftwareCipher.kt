package app.msime.android.credentials

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

fun softwareCipher(): AesGcmCipher {
    val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    return object : AesGcmCipher() {
        override fun sealingKey(): SecretKey = key
        override fun openingKey(): SecretKey = key
    }
}
