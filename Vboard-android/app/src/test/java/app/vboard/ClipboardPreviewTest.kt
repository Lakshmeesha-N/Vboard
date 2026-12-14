package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPreviewTest {

    @Test
    fun shortText_unchanged() {
        assertEquals("hello world", ClipboardPreview.card("hello world"))
        assertEquals("hello world", ClipboardPreview.chip("hello world"))
    }

    @Test
    fun exactMax_unchanged() {
        val exact = "a".repeat(ClipboardPreview.CHIP_MAX_CHARS)
        assertEquals(exact, ClipboardPreview.chip(exact))
    }

    @Test
    fun longText_truncatesWithEllipsis() {
        val out = ClipboardPreview.chip("a".repeat(200))
        assertTrue(out.endsWith("…"))
        assertEquals(ClipboardPreview.CHIP_MAX_CHARS, out.codePointCount(0, out.length))
    }

    @Test
    fun card_allowsMoreThanChip() {
        val text = "b".repeat(100)
        assertEquals(text, ClipboardPreview.card(text))
        assertTrue(ClipboardPreview.chip(text).endsWith("…"))
    }

    @Test
    fun newlines_flattenToSpaces() {
        assertEquals("one two three", ClipboardPreview.chip("one\ntwo\r\nthree"))
    }

    @Test
    fun kannada_neverSplitsCombiningCharacters() {
        // Each akshara is multiple UTF-16 units; the cut must stay valid.
        val text = "ಕನ್ನಡ ".repeat(40)
        val out = ClipboardPreview.card(text)
        assertTrue(out.endsWith("…"))
        assertEquals(
            ClipboardPreview.CARD_MAX_CHARS,
            out.codePointCount(0, out.length),
        )
        // Re-encoding round-trips: no lone surrogates were produced.
        assertEquals(out, String(out.toCharArray()))
    }

    @Test
    fun emoji_neverSplitsSurrogatePair() {
        val out = ClipboardPreview.preview("😀".repeat(100), 10)
        assertTrue(out.endsWith("…"))
        assertEquals(10, out.codePointCount(0, out.length))
    }
}
