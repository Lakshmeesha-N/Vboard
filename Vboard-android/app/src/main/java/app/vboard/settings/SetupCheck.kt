package app.vboard.settings

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat

/**
 * Thin system-state reader for launch routing (needs Context, so it is not
 * JVM-tested; the routing decision itself is pure [HomeRouter]). Mirrors the
 * checks MainActivity already performs for its own screen.
 */
object SetupCheck {

    fun isComplete(context: Context): Boolean {
        val store = SettingsStore(context)
        return SetupSteps.continueEnabled(
            isImeEnabled(context),
            isImeActive(context),
            isMicGranted(context),
            store.hasLanguages(),
        )
    }

    private fun isImeEnabled(context: Context): Boolean {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        return imm.enabledInputMethodList.any { it.packageName == context.packageName }
    }

    private fun isImeActive(context: Context): Boolean {
        return try {
            val current = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD,
            ) ?: return false
            current.startsWith("${context.packageName}/")
        } catch (_: Exception) {
            false
        }
    }

    private fun isMicGranted(context: Context): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO,
    ) == PackageManager.PERMISSION_GRANTED
}
