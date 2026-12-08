package app.vboard

import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pure AES-GCM codec (no Android imports, JVM-tested).
 * Key creation/storage lives in `AuthStore`; this object only seals/opens bytes.
 * The JCA provider (AndroidKeyStore on device) generates a fresh random 12-byte
 * IV per encryption; callers store it alongside the ciphertext. Never logs content.
 */
object AuthCrypto {

    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_BYTES = 12
    const val TAG_BITS = 128

    /** Returns `iv to cipherText`. */
    fun encrypt(key: SecretKey, plain: ByteArray): Pair<ByteArray, ByteArray> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        return iv to cipher.doFinal(plain)
    }

    /** Throws on wrong key, wrong IV, or tampered bytes. */
    fun decrypt(key: SecretKey, iv: ByteArray, cipherText: ByteArray): ByteArray {
        require(iv.size == IV_BYTES) { "invalid iv length" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(cipherText)
    }
}
