package app.vboard.settings

/**
 * Pure consent-prompt gate (no Android imports, JVM-tested). The prompt
 * shows once per account: skipped when this device already recorded a
 * choice for the account, or when the server already holds one
 * (`consent_updated_at` non-null in the cached /v1/me snapshot).
 */
object ConsentGate {

    fun shouldShow(seenForAccount: Boolean, serverConsentUpdatedAt: String?): Boolean =
        !seenForAccount && serverConsentUpdatedAt.isNullOrBlank()
}
