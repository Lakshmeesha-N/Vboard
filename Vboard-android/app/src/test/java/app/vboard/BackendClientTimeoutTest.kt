package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Test

class BackendClientTimeoutTest {

    @Test
    fun shortTake_oneSecondPlusMargin() {
        assertEquals(61_000L, BackendClient.callTimeoutMsForAudio(44 + 32_000))
    }

    @Test
    fun fortyFiveSeconds_scalesPastTwenty() {
        // 45s audio: 45s + 60s margin. The old flat 20s killed these.
        assertEquals(105_000L, BackendClient.callTimeoutMsForAudio(44 + 45 * 32_000))
    }

    @Test
    fun emptyOrTinyAudio_marginOnly() {
        assertEquals(60_000L, BackendClient.callTimeoutMsForAudio(0))
        assertEquals(60_000L, BackendClient.callTimeoutMsForAudio(44))
    }

    @Test
    fun hugeAudio_cappedAt240Seconds() {
        assertEquals(240_000L, BackendClient.callTimeoutMsForAudio(44 + 300 * 32_000))
    }
}
