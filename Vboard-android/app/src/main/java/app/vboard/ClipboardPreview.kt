package app.vboard

/**
 * One-line preview text for clipboard cards and the strip chip; pure Kotlin
 * so JVM tests cover it. Newlines flatten to spaces (previews are one
 * visual block), over-long input cuts on a code-point boundary with an
 * ellipsis so Kannada combining characters and emoji never split.
 * The full text always passes through on tap — this only shortens display.
 */
object ClipboardPreview {

    /** Card preview length (~3 lines in the grid). */
    const val CARD_MAX_CHARS = 120

    /** Strip chip preview length: one centered line, about 14 chars + ellipsis. */
    const val CHIP_MAX_CHARS = 14

    fun card(text: String): String = preview(text, CARD_MAX_CHARS)

    fun chip(text: String): String = preview(text, CHIP_MAX_CHARS)

    fun preview(text: String, maxChars: Int): String {
        require(maxChars >= 1)
        val flat = text.replace('\r', ' ').replace('\n', ' ')
            .replace(Regex("\\s+"), " ")
        if (flat.codePointCount(0, flat.length) <= maxChars) return flat
        val end = flat.offsetByCodePoints(0, maxChars - 1)
        return flat.substring(0, end) + "…"
    }
}
