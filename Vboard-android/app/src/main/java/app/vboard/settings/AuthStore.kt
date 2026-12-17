package app.vboard.settings

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import app.vboard.AuthCrypto
import app.vboard.AuthTokens
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * Holds login state. The access token lives in memory only (never on disk);
 * the refresh token is sealed with an AndroidKeyStore AES-GCM key and stored
 * in a dedicated prefs file that is excluded from backups.
 * Never logs tokens, emails, or names.
 */
class AuthStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Access token, memory only. Null when logged out or after process death. */
    @Volatile
    var accessToken: String? = null
        private set

    @Volatile
    var accessExpiresAtMs: Long = 0L
        private set

    fun isLoggedIn(): Boolean = prefs.contains(KEY_USER_ID)

    /** Stored account id (never logged); null when logged out. */
    fun getUserId(): String? = prefs.getString(KEY_USER_ID, null)

    fun getUserName(): String? = prefs.getString(KEY_USER_NAME, null)

    fun getUserEmail(): String? = prefs.getString(KEY_USER_EMAIL, null)

    fun saveLogin(tokens: AuthTokens) {
        accessToken = tokens.accessToken
        accessExpiresAtMs = System.currentTimeMillis() + tokens.expiresInSec.toLong() * 1000L
        prefs.edit {
            putString(KEY_REFRESH_SEALED, seal(tokens.refreshToken))
            putString(KEY_USER_ID, tokens.userId)
            putString(KEY_USER_EMAIL, tokens.email)
            putString(KEY_USER_NAME, tokens.name)
        }
    }

    /** Unsealed refresh token, or null when missing/unreadable. */
    fun getRefreshToken(): String? {
        val sealed = prefs.getString(KEY_REFRESH_SEALED, null) ?: return null
        return try {
            open(sealed)
        } catch (_: Exception) {
            null
        }
    }

    /** Wipes memory + disk state (dead 401 token, logout). */
    fun clear() {
        accessToken = null
        accessExpiresAtMs = 0L
        prefs.edit { clear() }
    }

    private fun seal(plain: String): String {
        val plainBytes = plain.toByteArray(Charsets.UTF_8)
        return try {
            val (iv, cipherText) = AuthCrypto.encrypt(key(), plainBytes)
            Base64.encodeToString(iv, Base64.NO_WRAP) +
                "." + Base64.encodeToString(cipherText, Base64.NO_WRAP)
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun open(sealed: String): String {
        val parts = sealed.split(".")
        if (parts.size != 2) throw IllegalArgumentException("bad sealed format")
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        if (iv.size != AuthCrypto.IV_BYTES) throw IllegalArgumentException("bad iv")
        val cipherText = Base64.decode(parts[1], Base64.NO_WRAP)
        val plainBytes = AuthCrypto.decrypt(key(), iv, cipherText)
        return try {
            plainBytes.toString(Charsets.UTF_8)
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    companion object {
        const val PREFS_NAME = "vboard_auth"
        const val KEY_REFRESH_SEALED = "refresh_sealed"
        const val KEY_USER_ID = "user_id"
        const val KEY_USER_EMAIL = "user_email"
        const val KEY_USER_NAME = "user_name"
        const val KEY_ALIAS = "vboard_auth_key"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
