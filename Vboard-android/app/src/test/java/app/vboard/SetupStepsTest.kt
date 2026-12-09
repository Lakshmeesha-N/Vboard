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
            ),
            SetupSteps.states(false, false, false, false)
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
            ),
            SetupSteps.states(true, false, false, false)
        )
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
                SetupSteps.State.UPCOMING,
            ),
            SetupSteps.states(true, true, false, false)
        )
        assertEquals(
            listOf(
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.DONE,
                SetupSteps.State.CURRENT,
            ),
            SetupSteps.states(true, true, true, false)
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
            ),
            SetupSteps.states(true, true, true, true)
        )
        assertTrue(SetupSteps.continueEnabled(true, true, true, true))
    }

    @Test
    fun continueDisabled_untilEveryStepDone() {
        assertFalse(SetupSteps.continueEnabled(true, true, true, false))
        assertFalse(SetupSteps.continueEnabled(true, true, false, true))
        assertFalse(SetupSteps.continueEnabled(true, false, true, true))
        assertFalse(SetupSteps.continueEnabled(false, true, true, true))
    }
}
