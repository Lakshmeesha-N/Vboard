package app.vboard.settings

import org.json.JSONObject

/**
 * Pure /v1/me model + cache codec (org.json is the test-only dep, so this
 * stays JVM-testable). Missing fields fall back to safe defaults; only a
 * non-JSON body parses to null. Holds counts/plan/name/email only.
 */
data class UsageSnapshot(
    val userId: String = "",
    val email: String = "",
    val name: String = "",
    val plan: String = "free",
    val wordsUsed: Long = 0L,
    val wordsLimit: Long = 0L,
    val resetsAt: String = "",
    val cleanupUsed: Long = 0L,
    val cleanupLimit: Long = 0L,
    val cleanupResetsAt: String = "",
    val streakDays: Long = 0L,
    val trainingConsent: Boolean = false,
    val consentUpdatedAt: String? = null,
    val fetchedAtMs: Long = 0L,
)

object MeParser {

    fun parse(body: String): UsageSnapshot? {
        val root = try {
            JSONObject(body)
        } catch (_: Exception) {
            return null
        }
        val user = root.optJSONObject("user")
        val voice = root.optJSONObject("voice")
        val cleanup = root.optJSONObject("cleanup")
        return UsageSnapshot(
            userId = user?.optString("id").orEmpty(),
            email = user?.optString("email").orEmpty(),
            name = user?.optString("name").orEmpty(),
            plan = root.optString("plan", "free").ifBlank { "free" },
            wordsUsed = voice?.optLong("words_used") ?: 0L,
            wordsLimit = voice?.optLong("words_limit") ?: 0L,
            resetsAt = voice?.optString("resets_at").orEmpty(),
            cleanupUsed = cleanup?.optLong("used") ?: 0L,
            cleanupLimit = cleanup?.optLong("limit") ?: 0L,
            cleanupResetsAt = cleanup?.optString("resets_at").orEmpty(),
            streakDays = root.optLong("streak_days"),
            trainingConsent = user?.optBoolean("training_consent", false) ?: false,
            consentUpdatedAt = optConsentUpdatedAt(user),
        )
    }

    /** `user.consent_updated_at`: ISO string, JSON null, or absent (old backend). */
    private fun optConsentUpdatedAt(user: JSONObject?): String? {
        if (user == null || user.isNull("consent_updated_at")) return null
        return user.optString("consent_updated_at").ifBlank { null }
    }

    fun encode(snapshot: UsageSnapshot): String = JSONObject()
        .put("user_id", snapshot.userId)
        .put("email", snapshot.email)
        .put("name", snapshot.name)
        .put("plan", snapshot.plan)
        .put("words_used", snapshot.wordsUsed)
        .put("words_limit", snapshot.wordsLimit)
        .put("resets_at", snapshot.resetsAt)
        .put("cleanup_used", snapshot.cleanupUsed)
        .put("cleanup_limit", snapshot.cleanupLimit)
        .put("cleanup_resets_at", snapshot.cleanupResetsAt)
        .put("streak_days", snapshot.streakDays)
        .put("training_consent", snapshot.trainingConsent)
        .put("consent_updated_at", snapshot.consentUpdatedAt ?: JSONObject.NULL)
        .put("fetched_at", snapshot.fetchedAtMs)
        .toString()

    fun decode(raw: String?): UsageSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val o = JSONObject(raw)
            UsageSnapshot(
                userId = o.optString("user_id"),
                email = o.optString("email"),
                name = o.optString("name"),
                plan = o.optString("plan", "free").ifBlank { "free" },
                wordsUsed = o.optLong("words_used"),
                wordsLimit = o.optLong("words_limit"),
                resetsAt = o.optString("resets_at"),
                cleanupUsed = o.optLong("cleanup_used"),
                cleanupLimit = o.optLong("cleanup_limit"),
                cleanupResetsAt = o.optString("cleanup_resets_at"),
                streakDays = o.optLong("streak_days"),
                trainingConsent = o.optBoolean("training_consent", false),
                consentUpdatedAt = if (o.isNull("consent_updated_at")) {
                    null
                } else {
                    o.optString("consent_updated_at").ifBlank { null }
                },
                fetchedAtMs = o.optLong("fetched_at"),
            )
        } catch (_: Exception) {
            null
        }
    }
}
