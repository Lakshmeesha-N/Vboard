package app.vboard

/**
 * In-memory clipboard history; pure Kotlin so JVM tests cover it.
 * Newest first. Each entry carries its copy time so the strip chip can
 * expire (only a fresh, unused clip earns the chip). Never persisted,
 * never sent anywhere, never logged.
 */
class ClipboardStore {

    private data class Entry(val text: String, val copiedAtMs: Long)

    private val items = mutableListOf<Entry>()

    /** Snapshot newest-first; the returned list is a copy. */
    fun snapshot(): List<String> = items.map { it.text }

    /**
     * Stores [text] at the top with copy time [nowMs]. Rejects blank or
     * over-long input entirely (no truncation). An exact duplicate moves to
     * the top with a fresh timestamp instead of doubling. Returns true when
     * the visible list changed.
     */
    fun offer(text: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (text.isBlank()) return false
        if (text.length > MAX_CHARS) return false
        val existing = items.indexOfFirst { it.text == text }
        if (existing == 0) return false
        if (existing > 0) items.removeAt(existing)
        items.add(0, Entry(text, nowMs))
        while (items.size > MAX_ITEMS) items.removeAt(items.size - 1)
        return true
    }

    /** Removes the entry at [index]; bad indices are a no-op returning false. */
    fun removeAt(index: Int): Boolean {
        if (index !in items.indices) return false
        items.removeAt(index)
        return true
    }

    /** Drops all entries. */
    fun clear() {
        items.clear()
    }

    /** Copy time of the newest entry, or null when history is empty. */
    fun newestCopyTimeMs(): Long? = items.firstOrNull()?.copiedAtMs

    /** Copy time of [text], or null when it was never stored. */
    fun copyTimeMs(text: String): Long? = items.firstOrNull { it.text == text }?.copiedAtMs

    companion object {
        /** Kept history depth; oldest evicts past this. */
        const val MAX_ITEMS = 20

        /** Longer copies are skipped entirely, never truncated. */
        const val MAX_CHARS = 700
    }
}
