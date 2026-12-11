package app.vboard

import org.json.JSONObject

/** Mirrors the `POST /v1/auth/google` 200 body. Never logged. */
data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSec: Int,
    val userId: String,
    /** Nullable in the spec; empty when the server omits it. */
    val email: String,
    /** Nullable in the spec; empty when the server omits it. */
    val name: String,
)

/**
 * Pure `AuthTokens` JSON parser (no Android imports, JVM-tested).
 * Returns null when the body is not usable JSON or misses required fields.
 * Never logs content.
 */
object AuthResponseParser {

    fun parse(json: String): AuthTokens? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        val access = root.optString("access_token", null as String?)?.ifEmpty { null }
            ?: return null
        val refresh = root.optString("refresh_token", null as String?)?.ifEmpty { null }
            ?: return null
        val expires = root.optInt("expires_in", -1)
        if (expires <= 0) return null
        val user = try {
            root.getJSONObject("user")
        } catch (_: Exception) {
            return null
        }
        val id = user.optString("id", null as String?)?.ifEmpty { null } ?: return null
        // Spec leaves email/name nullable (only id is required); default to empty.
        val email = user.optString("email").orEmpty()
        val name = user.optString("name").orEmpty()
        return AuthTokens(
            accessToken = access,
            refreshToken = refresh,
            expiresInSec = expires,
            userId = id,
            email = email,
            name = name,
        )
    }

    /** Extracts `detail` from 401/501 error bodies (string or single-item list). */
    fun parseErrorDetail(json: String): String? {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            return null
        }
        if (root.isNull("detail")) return null
        val arr = root.optJSONArray("detail")
        if (arr != null) {
            if (arr.length() == 0) return null
            val firstObj = arr.optJSONObject(0)
            if (firstObj != null) {
                if (firstObj.isNull("msg")) return null
                return firstObj.optString("msg", "").ifEmpty { null }
            }
            return (arr.opt(0) as? String)?.ifEmpty { null }
        }
        return root.optString("detail", "").ifEmpty { null }
    }
}
