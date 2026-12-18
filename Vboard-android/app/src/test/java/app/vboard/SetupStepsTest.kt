package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStepsTest {

    @Test
    fun nothingDone_firstStepIsCurrent() {
        assertEquals(
            listOf(
                SetupSteps.State.CURRENT,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
            ),
            SetupSteps.states(false, false, false, false, false)
        )
        assertFalse(SetupSteps.continueEnabled(false, false, false, false))
    }

    @Test
    fun stepsAdvanceInOrder() {
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
            ),
            SetupSteps.states(true, false, false, false, false)
        )
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
                SetupSteps.State.UPCOMING,
                SetupSteps.State.UPCOMING,
            ),
            SetupSteps.states(true, true, false, false, false)
        )
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
                SetupSteps.State.UPCOMING,
            ),
            SetupSteps.states(true, true, true, false, false)
        )
    }

    @Test
    fun freshInstall_heightStepIsCurrent_andContinueAcceptsDefault() {
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
            ),
            SetupSteps.states(true, true, true, true, heightDone = false)
        )
        assertTrue(SetupSteps.continueEnabled(true, true, true, true, heightSet = false))
    }

    @Test
    fun upgradedInstall_noStoredHeight_notBlockedFromHomeRoute() {
        val setupComplete = SetupSteps.continueEnabled(
            imeEnabled = true,
            imeActive = true,
            micGranted = true,
            hasLanguages = true,
            heightSet = false,
        )
        assertTrue(setupComplete)
        assertEquals(
            HomeRouter.Route.HOME,
            HomeRouter.decide(loggedIn = true, setupComplete = setupComplete),
        )
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
            ),
            SetupSteps.states(true, true, true, true),
        )
    }

    @Test
    fun allDone_continueEnabled() {
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
            ),
            SetupSteps.states(true, true, true, true, true)
        )
        assertTrue(SetupSteps.continueEnabled(true, true, true, true, heightSet = true))
    }

    @Test
    fun continueDisabled_untilRequiredStepsDone() {
        assertFalse(SetupSteps.continueEnabled(true, true, true, false, true))
        assertFalse(SetupSteps.continueEnabled(true, true, false, true, true))
        assertFalse(SetupSteps.continueEnabled(true, false, true, true, true))
        assertFalse(SetupSteps.continueEnabled(false, true, true, true, true))
        assertFalse(
            SetupSteps.continueEnabled(
                true, true, true, true,
                heightSet = false,
                allowDefaultHeight = false,
            )
        )
    }
}
