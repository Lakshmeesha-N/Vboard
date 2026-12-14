package app.vboard

/**
 * Pure one-shot logic for the suggestion-strip chip: a copy earns the chip
 * once. Only a different copy event (different text, or the same text
 * re-copied with a fresh timestamp) re-arms it; re-observing the identical
 * event never does. JVM-tested. The service owns one instance, so the flag
 * survives keyboard hide/show, rotation, and view recreates.
 */
class ClipTracker {

    private var lastText: String? = null
    private var lastTimeMs: Long? = null
    private var used = false

    /**
     * Records an observation of the stored newest copy. Returns true when
     * this copy may show the chip (not yet used).
     */
    fun onCopyObserved(text: String, timeMs: Long): Boolean {
        if (text != lastText || timeMs != lastTimeMs) {
            lastText = text
            lastTimeMs = timeMs
            used = false
        }
        return !used
    }

    /** Marks the current copy used; it never earns the chip again. */
    fun markUsed() {
        used = true
    }

    val isUsed: Boolean get() = used
}
