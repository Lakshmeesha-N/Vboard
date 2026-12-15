package app.vboard

/**
 * Pure keep-screen-on rule (no Android imports, JVM-tested). The IME window
 * stays awake while a take is recording or its result is still sending;
 * every other state lets the normal screen timeout apply.
 */
object ScreenAwake {

    fun shouldStayAwake(recording: Boolean, sending: Boolean): Boolean =
        recording || sending
}
