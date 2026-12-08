package app.vboard.settings

import app.vboard.AuthResponseParser
import app.vboard.BackendClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Single owner of token state. Every refresh goes through [mutex], so two
 * simultaneous callers can never reuse the same rotation refresh token
 * (reuse burns the whole session server-side).
 * Rotation rule: on 200 the new pair is saved BEFORE anything else is returned.
 * Not wired to voice calls. Never logs tokens.
 */
class TokenProvider(
    private val store: SettingsStore,
    private val auth: AuthStore,
) {
    private val mutex = Mutex()

    sealed interface RefreshOutcome {
        data class Success(val userName: String) : RefreshOutcome
        data object InvalidGrant : RefreshOutcome
        data object NetworkError : RefreshOutcome
        data object NoToken : RefreshOutcome
    }

    /** Memory token when still usable, else exactly one refresh attempt. */
    suspend fun validAccessToken(): String? = mutex.withLock {
        val now = System.currentTimeMillis()
        auth.accessToken?.takeIf { isUsable(now, auth.accessExpiresAtMs) }?.let { return@withLock it }
        when (refreshLocked()) {
            is RefreshOutcome.Success -> auth.accessToken
            else -> null
        }
    }

    /** Silent refresh; tells dead tokens apart from network trouble for the UI. */
    suspend fun refreshNow(): RefreshOutcome = mutex.withLock { refreshLocked() }

    private suspend fun refreshLocked(): RefreshOutcome {
        val refresh = auth.getRefreshToken() ?: return RefreshOutcome.NoToken
        val result = try {
            withContext(Dispatchers.IO) {
                BackendClient(store.getBackendUrl()).refresh(refresh, store.getDeviceId())
            }
        } catch (_: IOException) {
            return RefreshOutcome.NetworkError
        } catch (_: Exception) {
            return RefreshOutcome.NetworkError
        }
        if (result.httpCode == 200) {
            val tokens = AuthResponseParser.parse(result.body)
            if (tokens != null) {
                auth.saveLogin(tokens)
                return RefreshOutcome.Success(tokens.name)
            }
            return RefreshOutcome.NetworkError
        }
        if (result.httpCode == 401) {
            auth.clear()
            return RefreshOutcome.InvalidGrant
        }
        return RefreshOutcome.NetworkError
    }

    companion object {
        const val SAFETY_MARGIN_MS = 60_000L

        /** Pure expiry-margin check (JVM-tested). */
        fun isUsable(nowMs: Long, expiresAtMs: Long, marginMs: Long = SAFETY_MARGIN_MS): Boolean =
            nowMs + marginMs < expiresAtMs
    }
}
