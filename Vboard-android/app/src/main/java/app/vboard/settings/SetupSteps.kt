package app.vboard.settings

/**
 * Pure step-state logic for the Setup screen. No Android imports so it is
 * JVM-testable. Steps run in order: enable, switch, microphone, languages,
 * keyboard height. The first incomplete step is current; earlier steps are
 * done; later ones are upcoming. Keyboard height is non-blocking so upgraded
 * installs without a stored value are never bounced back to Setup.
 */
object SetupSteps {

    enum class State { DONE, CURRENT, UPCOMING }

    fun states(
        imeEnabled: Boolean,
        imeActive: Boolean,
        micGranted: Boolean,
        hasLanguages: Boolean,
        heightDone: Boolean = true,
    ): List<State> {
        val done = listOf(imeEnabled, imeActive, micGranted, hasLanguages, heightDone)
        val firstOpen = done.indexOf(false)
        return done.mapIndexed { index, isDone ->
            when {
                isDone -> State.DONE
                index == firstOpen -> State.CURRENT
                else -> State.UPCOMING
            }
        }
    }

    fun continueEnabled(
        imeEnabled: Boolean,
        imeActive: Boolean,
        micGranted: Boolean,
        hasLanguages: Boolean,
        heightSet: Boolean = false,
        allowDefaultHeight: Boolean = true,
    ): Boolean = imeEnabled && imeActive && micGranted && hasLanguages &&
        (heightSet || allowDefaultHeight)
}
