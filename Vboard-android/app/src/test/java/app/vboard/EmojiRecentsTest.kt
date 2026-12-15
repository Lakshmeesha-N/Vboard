package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiRecentsTest {

    @Test
    fun separator_isUnitSeparator() {
        assertEquals(0x1F, EmojiRecents.SEPARATOR_CODE)
        assertEquals("\u001F", EmojiRecents.SEPARATOR)
    }

    @Test
    fun offer_newestFirst() {
        val recents = EmojiRecents()
        recents.offer("😀")
        recents.offer("🐱")
        assertEquals(listOf("🐱", "😀"), recents.snapshot())
    }

    @Test
    fun offer_duplicateMovesToTop() {
        val recents = EmojiRecents()
        recents.offer("😀")
        recents.offer("🐱")
        recents.offer("🍕")
        assertTrue(recents.offer("😀"))
        assertEquals(listOf("😀", "🍕", "🐱"), recents.snapshot())
    }

    @Test
    fun offer_sameTopIsNoChange() {
        val recents = EmojiRecents()
        recents.offer("😀")
        assertFalse(recents.offer("😀"))
        assertEquals(listOf("😀"), recents.snapshot())
    }

    @Test
    fun offer_rejectsBlankAndTooLong() {
        val recents = EmojiRecents()
        assertFalse(recents.offer(""))
        assertFalse(recents.offer("   "))
        assertFalse(recents.offer("hello this is a sentence, not an emoji"))
        assertTrue(recents.snapshot().isEmpty())
    }

    @Test
    fun offer_rejectsEntryContainingSeparator() {
        val recents = EmojiRecents()
        assertFalse(recents.offer("😀" + EmojiRecents.SEPARATOR + "🐱"))
        assertTrue(recents.snapshot().isEmpty())
    }

    @Test
    fun offer_acceptsZwjSequence() {
        val recents = EmojiRecents()
        val family = "👨‍👩‍👧‍👦"
        assertTrue(recents.offer(family))
        assertEquals(listOf(family), recents.snapshot())
    }

    @Test
    fun offer_evictsOldestPastThirty() {
        val recents = EmojiRecents()
        val faces = listOf(
            "😀", "😁", "😂", "🤣", "😃", "😄", "😅", "😆",
            "😉", "😊", "😋", "😎", "😍", "😘", "🥰", "😗",
            "🙂", "🤗", "🤔", "😐", "😑", "🙄", "😏", "😴",
            "🤒", "😷", "🥳", "😇", "😜", "🤪", "🤩", "🥺",
        )
        faces.forEach { recents.offer(it) }
        val snap = recents.snapshot()
        assertEquals(EmojiRecents.MAX_ITEMS, snap.size)
        assertEquals("🥺", snap.first())
        assertEquals("😂", snap.last())
    }

    @Test
    fun setAll_sanitizesAndCaps() {
        val recents = EmojiRecents()
        recents.offer("🍕")
        recents.setAll(listOf("🐱", "", "🐱", "😀", "   "))
        assertEquals(listOf("🐱", "😀"), recents.snapshot())
    }

    @Test
    fun serialize_roundTrip() {
        val recents = EmojiRecents()
        recents.offer("😀")
        recents.offer("🐱")
        val raw = recents.serialize()
        assertEquals(listOf("🐱", "😀"), EmojiRecents.parse(raw))
        val restored = EmojiRecents()
        restored.setAll(EmojiRecents.parse(raw))
        assertEquals(listOf("🐱", "😀"), restored.snapshot())
    }

    @Test
    fun serialize_emptyIsEmpty() {
        assertEquals("", EmojiRecents().serialize())
    }

    @Test
    fun parse_nullAndEmptyGiveEmpty() {
        assertEquals(emptyList<String>(), EmojiRecents.parse(null))
        assertEquals(emptyList<String>(), EmojiRecents.parse(""))
    }
}
