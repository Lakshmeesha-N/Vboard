package app.vboard

/**
 * Recent-emoji history; pure Kotlin so JVM tests cover it. Newest first,
 * deduplicated to the top, capped at [MAX_ITEMS].
 *
 * Emoji are not sensitive, so persisting these is fine (see SettingsStore's
 * delimited-string key). Entries are single graphemes; over-long strings are
 * rejected rather than truncated so multi-code-point emoji never split.
 * Never logged.
 */
class EmojiRecents {

    private val items = mutableListOf<String>()

    /** Snapshot newest-first; the returned list is a copy. */
    fun snapshot(): List<String> = items.toList()

    /**
     * Records [emoji] at the top. Rejects blank or over-long input entirely.
     * An exact duplicate moves to the top instead of doubling. Returns true
     * when the visible list changed.
     */
    fun offer(emoji: String): Boolean {
        if (!isValid(emoji)) return false
        val existing = items.indexOf(emoji)
        if (existing == 0) return false
        if (existing > 0) items.removeAt(existing)
        items.add(0, emoji)
        while (items.size > MAX_ITEMS) items.removeAt(items.size - 1)
        return true
    }

    /**
     * Restores previously persisted entries newest-first. Sanitizes: drops
     * blank/over-long entries and later duplicates, keeps the first
     * [MAX_ITEMS]. Always replaces the current contents.
     */
    fun setAll(emojis: List<String>) {
        items.clear()
        for (emoji in emojis) {
            if (!isValid(emoji)) continue
            if (items.contains(emoji)) continue
            if (items.size >= MAX_ITEMS) break
            items.add(emoji)
        }
    }

    /** Serializes newest-first for one-string persistence. */
    fun serialize(): String = items.joinToString(SEPARATOR)

    private fun isValid(emoji: String): Boolean {
        if (emoji.isBlank()) return false
        if (emoji.contains(SEPARATOR)) return false
        return emoji.codePointCount(0, emoji.length) <= MAX_CODE_POINTS
    }

    companion object {
        /** Recent depth; oldest evicts past this. */
        const val MAX_ITEMS = 30

        /**
         * Longest single emoji accepted, in code points. Family ZWJ chains
         * are ~7; this leaves headroom without accepting pasted sentences.
         */
        const val MAX_CODE_POINTS = 12

        /**
         * Unit separator code point (U+001F). Built numerically so no raw
         * control character ever lives in source; it can never appear
         * inside an emoji.
         */
        const val SEPARATOR_CODE = 0x1F

        /** Unit separator string; see [SEPARATOR_CODE]. */
        val SEPARATOR: String = SEPARATOR_CODE.toChar().toString()

        /** Parses a [EmojiRecents.serialize] string; null/empty gives empty. */
        fun parse(raw: String?): List<String> {
            if (raw.isNullOrEmpty()) return emptyList()
            return raw.split(SEPARATOR)
        }
    }
}
