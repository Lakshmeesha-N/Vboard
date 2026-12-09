package app.vboard.settings

import app.vboard.settings.TokenProvider.RefreshOutcome

/**
 * Pure login-routing rules (no Android imports, JVM-tested).
 * Welcome is a router: cached login opens MainActivity immediately with no
 * network wait; MainActivity heals dead sessions in the background.
 * Never touches tokens, names, or network — decides only.
 */
object LoginGate {

    /** Enter MainActivity iff a sealed refresh token AND a cached user both exist. */
    fun shouldEnterMain(hasRefreshToken: Boolean, hasCachedUser: Boolean): Boolean =
        hasRefreshToken && hasCachedUser

    enum class RefreshAction { Stay, GoWelcome }

    /**
     * Background-refresh outcome mapping. Only a dead session (401) bounces
     * to Welcome; network trouble and missing tokens never block or log out.
     */
    fun onBackgroundRefresh(outcome: RefreshOutcome): RefreshAction = when (outcome) {
        is RefreshOutcome.Success -> RefreshAction.Stay
        RefreshOutcome.NetworkError -> RefreshAction.Stay
        RefreshOutcome.NoToken -> RefreshAction.Stay
        RefreshOutcome.InvalidGrant -> RefreshAction.GoWelcome
    }
}
