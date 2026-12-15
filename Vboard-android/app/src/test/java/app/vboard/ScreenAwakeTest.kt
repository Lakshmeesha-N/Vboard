package app.vboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenAwakeTest {

    @Test
    fun awakeWhileRecording() {
        assertTrue(ScreenAwake.shouldStayAwake(recording = true, sending = false))
        assertTrue(ScreenAwake.shouldStayAwake(recording = true, sending = true))
    }

    @Test
    fun awakeWhileSending() {
        assertTrue(ScreenAwake.shouldStayAwake(recording = false, sending = true))
    }

    @Test
    fun asleepOtherwise() {
        assertFalse(ScreenAwake.shouldStayAwake(recording = false, sending = false))
    }
}
