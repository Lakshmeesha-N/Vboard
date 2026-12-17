package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeDataTest {

    @Test
    fun greetingByHour() {
        assertEquals("Good evening", HomeData.greeting(0))
        assertEquals("Good evening", HomeData.greeting(4))
        assertEquals("Good morning", HomeData.greeting(5))
        assertEquals("Good morning", HomeData.greeting(11))
        assertEquals("Good afternoon", HomeData.greeting(12))
        assertEquals("Good afternoon", HomeData.greeting(16))
        assertEquals("Good evening", HomeData.greeting(17))
        assertEquals("Good evening", HomeData.greeting(23))
    }

    @Test
    fun firstNameExtraction() {
        assertEquals("Aarav", HomeData.firstName("Aarav Sharma"))
        assertEquals("Aarav", HomeData.firstName("  Aarav  "))
        assertEquals("Zoe", HomeData.firstName("Zoe"))
        assertEquals("", HomeData.firstName(""))
        assertEquals("", HomeData.firstName("   "))
        assertEquals("", HomeData.firstName(null))
    }

    @Test
    fun remainingWordsClampedAtZero() {
        assertEquals(760L, HomeData.remainingWords(1240L, 2000L))
        assertEquals(0L, HomeData.remainingWords(2000L, 2000L))
        assertEquals(0L, HomeData.remainingWords(2500L, 2000L))
    }

    @Test
    fun ringFraction() {
        assertEquals(0f, HomeData.ringFraction(0L, 2000L))
        assertEquals(0.62f, HomeData.ringFraction(1240L, 2000L))
        assertEquals(1f, HomeData.ringFraction(2000L, 2000L))
        assertEquals(1f, HomeData.ringFraction(2500L, 2000L))
        assertEquals(0f, HomeData.ringFraction(10L, 0L))
        assertEquals(0f, HomeData.ringFraction(-5L, 2000L))
    }

    @Test
    fun formatCount() {
        assertEquals("1,240", HomeData.formatCount(1240L))
        assertEquals("2,000", HomeData.formatCount(2000L))
        assertEquals("0", HomeData.formatCount(0L))
    }

    @Test
    fun planBadgeAndLabel() {
        assertEquals("FREE PLAN", HomeData.planBadge("free"))
        assertEquals("FREE PLAN", HomeData.planBadge("Free"))
        assertEquals("FREE PLAN", HomeData.planBadge(null))
        assertEquals("FREE PLAN", HomeData.planBadge(""))
        assertEquals("PREMIUM", HomeData.planBadge("premium"))
        assertEquals("PREMIUM", HomeData.planBadge("pro"))
        assertEquals("Free", HomeData.planLabel("free"))
        assertEquals("Premium", HomeData.planLabel("premium"))
    }

    @Test
    fun resetLineFromOffsetString() {
        // 2025-01-06 is a Monday; offset is taken as-is, no conversion.
        assertEquals(
            "Resets Monday, 12:00 AM",
            HomeData.resetLine("2025-01-06T00:00:00+05:30"),
        )
        // 2025-01-07 is a Tuesday.
        assertEquals(
            "Resets Tuesday, 3:30 PM",
            HomeData.resetLine("2025-01-07T15:30:00Z"),
        )
        assertEquals(
            "Resets Tuesday, 12:00 PM",
            HomeData.resetLine("2025-01-07 12:00:00"),
        )
    }

    @Test
    fun resetLineRejectsBadInput() {
        assertNull(HomeData.resetLine(null))
        assertNull(HomeData.resetLine(""))
        assertNull(HomeData.resetLine("not a date"))
        assertNull(HomeData.resetLine("2025-13-40T99:99:99"))
    }

    @Test
    fun resetWeekdayExtractsDayOnly() {
        assertEquals("Monday", HomeData.resetWeekday("2025-01-06T00:00:00+05:30"))
        assertEquals("Tuesday", HomeData.resetWeekday("2025-01-07 12:00:00"))
    }

    @Test
    fun resetWeekdayRejectsBadInput() {
        assertNull(HomeData.resetWeekday(null))
        assertNull(HomeData.resetWeekday(""))
        assertNull(HomeData.resetWeekday("not a date"))
    }
}
