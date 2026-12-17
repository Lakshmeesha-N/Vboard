package app.vboard.settings

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsentGateTest {

    @Test
    fun unseenAccountWithoutServerChoiceShowsPrompt() {
        assertTrue(ConsentGate.shouldShow(seenForAccount = false, serverConsentUpdatedAt = null))
        assertTrue(ConsentGate.shouldShow(seenForAccount = false, serverConsentUpdatedAt = ""))
    }

    @Test
    fun seenAccountSkipsPrompt() {
        assertFalse(ConsentGate.shouldShow(seenForAccount = true, serverConsentUpdatedAt = null))
        assertFalse(
            ConsentGate.shouldShow(
                seenForAccount = true,
                serverConsentUpdatedAt = "2026-01-01T00:00:00Z",
            ),
        )
    }

    @Test
    fun serverChoiceSkipsPromptEvenWhenUnseenLocally() {
        assertFalse(
            ConsentGate.shouldShow(
                seenForAccount = false,
                serverConsentUpdatedAt = "2026-01-01T00:00:00Z",
            ),
        )
    }
}
