package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class BoardHeightTest {

    @Test
    fun defaultConstant_matchesToday() {
        assertEquals(51, BoardHeight.DEFAULT_DP)
        assertEquals(40, BoardHeight.MIN_DP)
        assertEquals(70, BoardHeight.MAX_DP)
    }

    @Test
    fun clamp_boundsAndInside() {
        assertEquals(40, BoardHeight.clamp(10))
        assertEquals(40, BoardHeight.clamp(39))
        assertEquals(40, BoardHeight.clamp(40))
        assertEquals(51, BoardHeight.clamp(51))
        assertEquals(70, BoardHeight.clamp(70))
        assertEquals(70, BoardHeight.clamp(120))
    }

    @Test
    fun fromDrag_downIncreases_upDecreases_zeroUnchanged() {
        assertEquals(56, BoardHeight.fromDrag(51, 15f, 3f))
        assertEquals(46, BoardHeight.fromDrag(51, -15f, 3f))
        assertEquals(51, BoardHeight.fromDrag(51, 0f, 3f))
    }

    @Test
    fun fromDrag_hugeDragClampsAtBounds() {
        assertEquals(70, BoardHeight.fromDrag(51, 5000f, 2f))
        assertEquals(40, BoardHeight.fromDrag(51, -5000f, 2f))
    }

    @Test
    fun fromDrag_nonPositiveOrNonFiniteDensity_returnsClampedStart() {
        assertEquals(51, BoardHeight.fromDrag(51, 100f, 0f))
        assertEquals(51, BoardHeight.fromDrag(51, 100f, -2f))
        assertEquals(40, BoardHeight.fromDrag(20, 100f, 0f))
        assertEquals(70, BoardHeight.fromDrag(90, -100f, Float.NaN))
        assertEquals(51, BoardHeight.fromDrag(51, Float.POSITIVE_INFINITY, 2f))
    }

    @Test
    fun summary_formatsClampedNumbersOnly() {
        assertEquals("51 dp", BoardHeight.summary(51))
        assertEquals("40 dp", BoardHeight.summary(10))
        assertEquals("70 dp", BoardHeight.summary(99))
    }
}
