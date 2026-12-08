package app.vboard

import app.vboard.settings.TokenProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM tests for the access-token usability margin (no Android calls). */
class TokenExpiryTest {

    @Test
    fun freshTokenIsUsable() {
        assertTrue(TokenProvider.isUsable(nowMs = 1_000L, expiresAtMs = 1_000L + 900_000L))
    }

    @Test
    fun insideMarginIsNotUsable() {
        assertFalse(TokenProvider.isUsable(nowMs = 1_000L, expiresAtMs = 1_000L + 59_000L))
    }

    @Test
    fun expiredIsNotUsable() {
        assertFalse(TokenProvider.isUsable(nowMs = 2_000_000L, expiresAtMs = 1_000_000L))
    }

    @Test
    fun customMarginHonored() {
        assertTrue(TokenProvider.isUsable(0L, 100_000L, marginMs = 99_999L))
        assertFalse(TokenProvider.isUsable(0L, 100_000L, marginMs = 100_000L))
    }
}
