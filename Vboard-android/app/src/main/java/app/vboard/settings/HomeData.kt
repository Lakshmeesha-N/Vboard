package app.vboard.settings

import java.util.Calendar
import java.util.Locale

/**
 * Pure Home display rules (no Android imports, JVM-tested). Never touches
 * tokens, audio, or typed text — counts and names only.
 */
object HomeData {

    fun greeting(hour24: Int): String = when (hour24) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        else -> "Good evening"
    }

    /** First whitespace-separated token, unchanged; empty when missing. */
    fun firstName(fullName: String?): String =
        fullName?.trim()?.split(Regex("\\s+"))?.firstOrNull().orEmpty()

    /** Never negative: over-limit usage shows 0 remaining. */
    fun remainingWords(used: Long, limit: Long): Long =
        (limit - used).coerceAtLeast(0L)

    /** 0..1 fraction for the ring; full at or above the limit. */
    fun ringFraction(used: Long, limit: Long): Float {
        if (limit <= 0L) return 0f
        return (used.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    }

    fun formatCount(n: Long): String = String.format(Locale.US, "%,d", n)

    /** "FREE PLAN" for free/missing, "PREMIUM" for any other plan value. */
    fun planBadge(plan: String?): String =
        if (plan.equals("free", ignoreCase = true) || plan.isNullOrBlank()) "FREE PLAN" else "PREMIUM"

    fun planLabel(plan: String?): String =
        if (planBadge(plan) == "FREE PLAN") "Free" else "Premium"

    private val RESET_RE = Regex("""(\d{4})-(\d{2})-(\d{2})[T ](\d{2}):(\d{2})""")
    private val WEEKDAYS = arrayOf(
        "", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday",
    )

    /** Weekday inside resets_at ("Monday"), or null when it cannot be parsed. */
    fun resetWeekday(resetsAt: String?): String? {
        val match = resetsAt?.let { RESET_RE.find(it) } ?: return null
        val (year, month, day) = match.destructured
        return try {
            val cal = Calendar.getInstance().apply { isLenient = false }
            cal.set(year.toInt(), month.toInt() - 1, day.toInt())
            WEEKDAYS[cal.get(Calendar.DAY_OF_WEEK)]
        } catch (_: Exception) {
            null
        }
    }

    /**
     * "Resets Monday, 12:00 AM" from the wall time inside resets_at.
     * No timezone math: the offset in the string is taken as-is.
     */
    fun resetLine(resetsAt: String?): String? {
        val match = resetsAt?.let { RESET_RE.find(it) } ?: return null
        val (year, month, day, hour, minute) = match.destructured
        val weekday = try {
            val cal = Calendar.getInstance().apply { isLenient = false }
            cal.set(year.toInt(), month.toInt() - 1, day.toInt())
            WEEKDAYS[cal.get(Calendar.DAY_OF_WEEK)]
        } catch (_: Exception) {
            return null
        }
        val h = hour.toInt()
        val time = when {
            h == 0 -> "12:$minute AM"
            h < 12 -> "$h:$minute AM"
            h == 12 -> "12:$minute PM"
            else -> "${h - 12}:$minute PM"
        }
        return "Resets $weekday, $time"
    }
}
