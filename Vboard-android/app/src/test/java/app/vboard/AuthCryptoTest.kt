package app.vboard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import javax.crypto.KeyGenerator

/** Pure-JVM tests for the AES-GCM codec (key comes from the JVM, never the Keystore). */
class AuthCryptoTest {

    private fun key() = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()

    @Test
    fun roundTrip() {
        val k = key()
        val plain = "refresh-token-value".toByteArray(Charsets.UTF_8)
        val (iv, cipherText) = AuthCrypto.encrypt(k, plain)
        assertEquals(AuthCrypto.IV_BYTES, iv.size)
        assertArrayEquals(plain, AuthCrypto.decrypt(k, iv, cipherText))
    }

    @Test
    fun ivIsRandomPerEncryption() {
        val k = key()
        val (iv1, _) = AuthCrypto.encrypt(k, "x".toByteArray(Charsets.UTF_8))
        val (iv2, _) = AuthCrypto.encrypt(k, "x".toByteArray(Charsets.UTF_8))
        assertFalse(iv1.contentEquals(iv2))
    }

    @Test
    fun wrongKeyFails() {
        val (iv, cipherText) = AuthCrypto.encrypt(key(), "x".toByteArray(Charsets.UTF_8))
        try {
            AuthCrypto.decrypt(key(), iv, cipherText)
            fail("expected decryption with the wrong key to fail")
        } catch (_: Exception) {
        }
    }

    @Test
    fun tamperedBytesFail() {
        val k = key()
        val (iv, cipherText) = AuthCrypto.encrypt(k, "x".toByteArray(Charsets.UTF_8))
        cipherText[0] = (cipherText[0].toInt() xor 0xFF).toByte()
        try {
            AuthCrypto.decrypt(k, iv, cipherText)
            fail("expected decryption of tampered bytes to fail")
        } catch (_: Exception) {
        }
    }
}
