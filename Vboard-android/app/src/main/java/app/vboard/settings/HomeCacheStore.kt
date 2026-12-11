package app.vboard.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Last successful /v1/me result (counts, plan, name, email only — no tokens,
 * no audio, no typed text). Shown instantly on open; refreshed in background.
 * Excluded from backups like the other prefs files.
 */
class HomeCacheStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): UsageSnapshot? = MeParser.decode(prefs.getString(KEY_SNAPSHOT, null))

    fun save(snapshot: UsageSnapshot) {
        val stamped = snapshot.copy(fetchedAtMs = System.currentTimeMillis())
        prefs.edit { putString(KEY_SNAPSHOT, MeParser.encode(stamped)) }
    }

    fun clear() {
        prefs.edit { remove(KEY_SNAPSHOT) }
    }

    companion object {
        const val PREFS_NAME = "vboard_usage"
        const val KEY_SNAPSHOT = "snapshot"
    }
}
