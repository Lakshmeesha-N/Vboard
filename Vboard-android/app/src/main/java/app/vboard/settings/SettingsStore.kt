package app.vboard.settings

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import androidx.core.content.edit
import app.vboard.MinimizePolicy
import java.util.UUID

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val idPrefs: SharedPreferences =
        context.getSharedPreferences(PREFS_ID_NAME, Context.MODE_PRIVATE)

    fun getLanguagesCsv(): String? = prefs.getString(KEY_LANGUAGES, null)

    fun getLanguages(): List<String> = LanguageList.parse(getLanguagesCsv())

    fun hasLanguages(): Boolean = LanguageList.hasLanguages(getLanguagesCsv())

    fun setLanguagesCsv(csv: String?): Boolean {
        if (!LanguageList.hasLanguages(csv)) return false
        prefs.edit { putString(KEY_LANGUAGES, csv) }
        return true
    }

    fun getBackendUrl(): String =
        prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL) ?: DEFAULT_BACKEND_URL

    fun setBackendUrl(raw: String): Boolean {
        val url = raw.trim().trimEnd('/')
        if (url.isEmpty() || url.length > MAX_BACKEND_URL_LENGTH) return false
        if (url.any { it.isWhitespace() }) return false
        val lower = url.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        val parsed = Uri.parse(url)
        if (parsed.host.isNullOrEmpty()) return false
        if (parsed.encodedUserInfo != null) return false
        prefs.edit { putString(KEY_BACKEND_URL, url) }
        return true
    }

    fun getDeviceId(): String {
        val existing = idPrefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) {
            try {
                UUID.fromString(existing)
                return existing
            } catch (_: IllegalArgumentException) {
            }
        }
        val fresh = UUID.randomUUID().toString()
        idPrefs.edit { putString(KEY_DEVICE_ID, fresh) }
        return fresh
    }

    fun wasMicRequested(): Boolean = prefs.getBoolean(KEY_MIC_REQUESTED, false)

    fun setMicRequested() {
        prefs.edit { putBoolean(KEY_MIC_REQUESTED, true) }
    }

    fun hasSeenTour(): Boolean = prefs.getBoolean(KEY_TOUR_SEEN, false)

    fun setTourSeen() {
        prefs.edit { putBoolean(KEY_TOUR_SEEN, true) }
    }

    /** Consent prompt seen for this account (keyed by user id, never logged). */
    fun hasSeenConsent(userId: String?): Boolean =
        !userId.isNullOrBlank() && prefs.getBoolean(KEY_CONSENT_SEEN_PREFIX + userId, false)

    fun setConsentSeen(userId: String?) {
        if (userId.isNullOrBlank()) return
        prefs.edit { putBoolean(KEY_CONSENT_SEEN_PREFIX + userId, true) }
    }

    fun isMinimized(): Boolean = prefs.getBoolean(KEY_MINIMIZED, false)

    fun setMinimized(value: Boolean) {
        prefs.edit { putBoolean(KEY_MINIMIZED, value) }
    }

    /** Saved pill top-left in px; null when never placed. */
    fun getMinimizePosition(): Pair<Int, Int>? {
        val x = prefs.getInt(KEY_MINIMIZE_X, -1)
        val y = prefs.getInt(KEY_MINIMIZE_Y, -1)
        return if (x < 0 || y < 0) null else x to y
    }

    fun setMinimizePosition(x: Int, y: Int) {
        prefs.edit {
            putInt(KEY_MINIMIZE_X, x)
            putInt(KEY_MINIMIZE_Y, y)
        }
    }

    fun getMinimizeOrientation(): MinimizePolicy.Orientation {
        return if (prefs.getString(KEY_MINIMIZE_ORIENTATION, null) == ORIENTATION_HORIZONTAL) {
            MinimizePolicy.Orientation.HORIZONTAL
        } else {
            MinimizePolicy.Orientation.VERTICAL
        }
    }

    fun setMinimizeOrientation(value: MinimizePolicy.Orientation) {
        prefs.edit {
            putString(
                KEY_MINIMIZE_ORIENTATION,
                if (value == MinimizePolicy.Orientation.HORIZONTAL) ORIENTATION_HORIZONTAL
                else ORIENTATION_VERTICAL,
            )
        }
    }

    /**
     * Recent emoji as one delimited string (see EmojiRecents); empty when
     * none. Emoji are not sensitive, so persisting them is fine.
     */
    fun getEmojiRecent(): String = prefs.getString(KEY_EMOJI_RECENT, "") ?: ""

    fun setEmojiRecent(raw: String) {
        prefs.edit { putString(KEY_EMOJI_RECENT, raw) }
    }

    fun hasKeyboardHeight(): Boolean = prefs.contains(KEY_KEYBOARD_HEIGHT)

    fun getKeyboardHeightDp(): Int {
        if (!prefs.contains(KEY_KEYBOARD_HEIGHT)) return BoardHeight.DEFAULT_DP
        return BoardHeight.clamp(prefs.getInt(KEY_KEYBOARD_HEIGHT, BoardHeight.DEFAULT_DP))
    }

    fun setKeyboardHeightDp(dp: Int) {
        prefs.edit { putInt(KEY_KEYBOARD_HEIGHT, BoardHeight.clamp(dp)) }
    }

    companion object {
        const val PREFS_NAME = "vboard"
        const val PREFS_ID_NAME = "vboard_id"
        const val KEY_LANGUAGES = "languages"
        const val KEY_BACKEND_URL = "backend_url"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_MIC_REQUESTED = "mic_requested"
        const val KEY_TOUR_SEEN = "tour_seen"
        const val KEY_CONSENT_SEEN_PREFIX = "consent_seen_"
        const val KEY_MINIMIZED = "minimized"
        const val KEY_MINIMIZE_X = "minimize_x"
        const val KEY_MINIMIZE_Y = "minimize_y"
        const val KEY_MINIMIZE_ORIENTATION = "minimize_orientation"
        const val KEY_EMOJI_RECENT = "emoji_recent"
        const val KEY_KEYBOARD_HEIGHT = "keyboard_height_dp"
        const val ORIENTATION_VERTICAL = "vertical"
        const val ORIENTATION_HORIZONTAL = "horizontal"
        const val DEFAULT_BACKEND_URL = "https://vboard-fujl.onrender.com"
        const val MAX_BACKEND_URL_LENGTH = 2048
    }
}
