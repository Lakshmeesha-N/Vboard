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

    @Test
    fun limitMessage_voiceAndCleanupStaySeparate() {
        assertEquals(
            "Weekly limit reached. Resets Monday, 12:00 AM.",
            HomeData.limitMessage("Weekly", "2025-01-06T00:00:00+05:30"),
        )
        assertEquals(
            "Daily limit reached. Resets Tuesday, 12:00 AM.",
            HomeData.limitMessage("Daily", "2025-01-07T00:00:00+05:30"),
        )
        assertEquals(
            "Cleanup limit reached. Resets Monday, 12:00 AM.",
            HomeData.limitMessage("Cleanup", "2025-01-06T00:00:00+05:30"),
        )
        assertEquals("Cleanup limit reached.", HomeData.limitMessage("Cleanup", ""))
    }

    @Test
    fun voiceLimitMessage_nullUntilAtLimit() {
        // 2024-12-30 local noon: reset (Jan 6) is a week away -> Weekly.
        val dec30 = java.util.Calendar.getInstance().apply { set(2024, 11, 30, 12, 0, 0) }.timeInMillis
        assertNull(HomeData.voiceLimitMessage(99L, 100L, "2025-01-06T00:00:00", dec30))
        assertNull(HomeData.voiceLimitMessage(100L, 0L, "2025-01-06T00:00:00", dec30))
        assertEquals(
            "Weekly limit reached. Resets Monday, 12:00 AM.",
            HomeData.voiceLimitMessage(100L, 100L, "2025-01-06T00:00:00", dec30),
        )
    }

    @Test
    fun voicePeriodLabel_tomorrowIsDailyFurtherIsWeekly() {
        // 2025-01-06 (Mon) seen from 2025-01-05: tomorrow -> Daily.
        // Seen from 2024-12-30: a week away -> Weekly. Dates only, local Calendar.
        val jan5 = java.util.Calendar.getInstance().apply { set(2025, 0, 5, 12, 0, 0) }.timeInMillis
        val dec30 = java.util.Calendar.getInstance().apply { set(2024, 11, 30, 12, 0, 0) }.timeInMillis
        assertEquals("Daily", HomeData.voicePeriodLabel("2025-01-06T00:00:00", jan5))
        assertEquals("Weekly", HomeData.voicePeriodLabel("2025-01-06T00:00:00", dec30))
        assertEquals("Weekly", HomeData.voicePeriodLabel(null, jan5))
    }

    @Test
    fun cleanupLimitMessage_nullUntilAtLimit() {
        assertNull(HomeData.cleanupLimitMessage(4L, 5L, "2025-01-06T00:00:00"))
        assertEquals(
            "Cleanup limit reached. Resets Monday, 12:00 AM.",
            HomeData.cleanupLimitMessage(5L, 5L, "2025-01-06T00:00:00"),
        )
        assertEquals("Cleanup limit reached.", HomeData.cleanupLimitMessage(5L, 5L, ""))
    }
}
