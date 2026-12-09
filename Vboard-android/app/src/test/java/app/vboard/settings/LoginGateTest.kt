package app.vboard.settings

import app.vboard.settings.TokenProvider.RefreshOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginGateTest {

    @Test
    fun enterMainOnlyWithTokenAndCachedUser() {
        assertTrue(LoginGate.shouldEnterMain(hasRefreshToken = true, hasCachedUser = true))
        assertFalse(LoginGate.shouldEnterMain(hasRefreshToken = true, hasCachedUser = false))
        assertFalse(LoginGate.shouldEnterMain(hasRefreshToken = false, hasCachedUser = true))
        assertFalse(LoginGate.shouldEnterMain(hasRefreshToken = false, hasCachedUser = false))
    }

    @Test
    fun onlyInvalidGrantGoesToWelcome() {
        assertEquals(
            LoginGate.RefreshAction.Stay,
            LoginGate.onBackgroundRefresh(RefreshOutcome.Success("A"))
        )
        assertEquals(
            LoginGate.RefreshAction.Stay,
            LoginGate.onBackgroundRefresh(RefreshOutcome.NetworkError)
        )
        assertEquals(
            LoginGate.RefreshAction.Stay,
            LoginGate.onBackgroundRefresh(RefreshOutcome.NoToken)
        )
        assertEquals(
            LoginGate.RefreshAction.GoWelcome,
            LoginGate.onBackgroundRefresh(RefreshOutcome.InvalidGrant)
        )
    }
}
