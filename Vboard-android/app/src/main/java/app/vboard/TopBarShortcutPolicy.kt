package app.vboard

/**
 * Visibility rule for the one-tap Small mode shortcut in the idle top bar.
 * Pure Kotlin, Android-free, so JVM tests cover it.
 */
object TopBarShortcutPolicy {

    /**
     * Shows the icon only when the tools row is closed, the suggestion strip
     * holds no words, and the idle row itself is visible (never in the
     * recording/processing/agent faces).
     */
    fun shouldShow(toolsOpen: Boolean, hasSuggestions: Boolean, idleVisible: Boolean): Boolean =
        !toolsOpen && !hasSuggestions && idleVisible
}
