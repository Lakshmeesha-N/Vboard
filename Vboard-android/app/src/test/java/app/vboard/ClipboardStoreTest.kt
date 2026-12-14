package app.vboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardStoreTest {

    @Test
    fun offer_newestFirst() {
        val store = ClipboardStore()
        store.offer("first")
        store.offer("second")
        assertEquals(listOf("second", "first"), store.snapshot())
    }

    @Test
    fun offer_duplicateMovesToTop() {
        val store = ClipboardStore()
        store.offer("a")
        store.offer("b")
        store.offer("c")
        assertTrue(store.offer("a"))
        assertEquals(listOf("a", "c", "b"), store.snapshot())
    }

    @Test
    fun offer_sameTopIsNoChange() {
        val store = ClipboardStore()
        store.offer("a")
        assertFalse(store.offer("a"))
        assertEquals(listOf("a"), store.snapshot())
    }

    @Test
    fun offer_rejectsBlankAndTooLong() {
        val store = ClipboardStore()
        assertFalse(store.offer(""))
        assertFalse(store.offer("   "))
        assertFalse(store.offer("x".repeat(ClipboardStore.MAX_CHARS + 1)))
        assertTrue(store.snapshot().isEmpty())
    }

    @Test
    fun offer_acceptsExactlyMaxChars() {
        val store = ClipboardStore()
        val text = "y".repeat(ClipboardStore.MAX_CHARS)
        assertTrue(store.offer(text))
        assertEquals(listOf(text), store.snapshot())
    }

    @Test
    fun offer_evictsOldestPastTwenty() {
        val store = ClipboardStore()
        for (i in 1..22) store.offer("item$i")
        val snap = store.snapshot()
        assertEquals(ClipboardStore.MAX_ITEMS, snap.size)
        assertEquals("item22", snap.first())
        assertEquals("item3", snap.last())
    }

    @Test
    fun removeAt_deletesOneEntry() {
        val store = ClipboardStore()
        store.offer("a")
        store.offer("b")
        assertTrue(store.removeAt(1))
        assertEquals(listOf("b"), store.snapshot())
    }

    @Test
    fun removeAt_badIndexNoOp() {
        val store = ClipboardStore()
        store.offer("a")
        assertFalse(store.removeAt(5))
        assertFalse(store.removeAt(-1))
        assertEquals(listOf("a"), store.snapshot())
    }

    @Test
    fun clear_emptiesHistory() {
        val store = ClipboardStore()
        store.offer("a")
        store.offer("b")
        store.clear()
        assertTrue(store.snapshot().isEmpty())
    }

    @Test
    fun newestCopyTime_nullWhenEmpty() {
        assertEquals(null, ClipboardStore().newestCopyTimeMs())
    }

    @Test
    fun newestCopyTime_tracksLatestOffer() {
        val store = ClipboardStore()
        store.offer("a", 1000L)
        assertEquals(1000L, store.newestCopyTimeMs())
        store.offer("b", 2000L)
        assertEquals(2000L, store.newestCopyTimeMs())
    }

    @Test
    fun newestCopyTime_duplicateRecopyRefreshesTime() {
        val store = ClipboardStore()
        store.offer("a", 1000L)
        store.offer("b", 2000L)
        assertTrue(store.offer("a", 3000L))
        assertEquals(3000L, store.newestCopyTimeMs())
        assertEquals(listOf("a", "b"), store.snapshot())
    }

    @Test
    fun copyTimeMs_returnsTimeForKnownText() {
        val store = ClipboardStore()
        store.offer("a", 1000L)
        store.offer("b", 2000L)
        assertEquals(1000L, store.copyTimeMs("a"))
        assertEquals(2000L, store.copyTimeMs("b"))
    }

    @Test
    fun copyTimeMs_nullForUnknownOrCleared() {
        val store = ClipboardStore()
        store.offer("a", 1000L)
        assertEquals(null, store.copyTimeMs("nope"))
        store.clear()
        assertEquals(null, store.copyTimeMs("a"))
    }

    @Test
    fun newestCopyTime_clearResetsToNull() {
        val store = ClipboardStore()
        store.offer("a", 1000L)
        store.clear()
        assertEquals(null, store.newestCopyTimeMs())
    }
}
