package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MeParserTest {

    private val fullBody = """
        {
          "user": {"id": "u1", "email": "a@example.com", "name": "Aarav Sharma"},
          "plan": "free",
          "voice": {"words_used": 1240, "words_limit": 2000, "resets_at": "2025-01-06T00:00:00+05:30"},
          "cleanup": {"used": 12, "limit": 500, "resets_at": "2025-01-06T00:00:00+05:30"},
          "streak_days": 5
        }
    """.trimIndent()

    @Test
    fun parsesFullBody() {
        val s = MeParser.parse(fullBody)
        assertNotNull(s)
        s!!
        assertEquals("u1", s.userId)
        assertEquals("a@example.com", s.email)
        assertEquals("Aarav Sharma", s.name)
        assertEquals("free", s.plan)
        assertEquals(1240L, s.wordsUsed)
        assertEquals(2000L, s.wordsLimit)
        assertEquals("2025-01-06T00:00:00+05:30", s.resetsAt)
        assertEquals(12L, s.cleanupUsed)
        assertEquals(500L, s.cleanupLimit)
        assertEquals("2025-01-06T00:00:00+05:30", s.cleanupResetsAt)
        assertEquals(5L, s.streakDays)
    }

    @Test
    fun missingFieldsFallBackToDefaults() {
        val s = MeParser.parse("{}")
        assertNotNull(s)
        s!!
        assertEquals("", s.userId)
        assertEquals("", s.email)
        assertEquals("free", s.plan)
        assertEquals(0L, s.wordsUsed)
        assertEquals(0L, s.streakDays)
    }

    @Test
    fun invalidBodyIsNull() {
        assertNull(MeParser.parse(""))
        assertNull(MeParser.parse("not json"))
        assertNull(MeParser.parse("[1,2]"))
    }

    @Test
    fun cacheRoundTrip() {
        val original = UsageSnapshot(
            userId = "u1",
            email = "a@example.com",
            name = "Aarav",
            plan = "premium",
            wordsUsed = 10L,
            wordsLimit = 100L,
            resetsAt = "2025-01-06T00:00:00+05:30",
            cleanupUsed = 1L,
            cleanupLimit = 50L,
            cleanupResetsAt = "2025-01-06T00:00:00+05:30",
            streakDays = 3L,
            fetchedAtMs = 123456789L,
        )
        val loaded = MeParser.decode(MeParser.encode(original))
        assertNotNull(loaded)
        assertEquals(original, loaded)
    }

    @Test
    fun decodeRejectsBadInput() {
        assertNull(MeParser.decode(null))
        assertNull(MeParser.decode(""))
        assertNull(MeParser.decode("corrupted{"))
    }
}
