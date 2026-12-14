package app.vboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipTrackerTest {

    @Test
    fun newCopy_mayShow() {
        assertTrue(ClipTracker().onCopyObserved("a", 1000L))
    }

    @Test
    fun sameEventObservedTwice_staysEligibleUntilUsed() {
        val tracker = ClipTracker()
        assertTrue(tracker.onCopyObserved("a", 1000L))
        assertTrue(tracker.onCopyObserved("a", 1000L))
    }

    @Test
    fun usedCopy_neverShowsAgain() {
        val tracker = ClipTracker()
        tracker.onCopyObserved("a", 1000L)
        tracker.markUsed()
        assertTrue(tracker.isUsed)
        assertFalse(tracker.onCopyObserved("a", 1000L))
    }

    @Test
    fun differentText_rearmsChip() {
        val tracker = ClipTracker()
        tracker.onCopyObserved("a", 1000L)
        tracker.markUsed()
        assertTrue(tracker.onCopyObserved("b", 2000L))
    }

    @Test
    fun sameTextFreshTimestamp_rearmsChip() {
        val tracker = ClipTracker()
        tracker.onCopyObserved("a", 1000L)
        tracker.markUsed()
        assertTrue(tracker.onCopyObserved("a", 3000L))
    }

    @Test
    fun usedCopy_newFieldObservation_staysUsed() {
        val tracker = ClipTracker()
        tracker.onCopyObserved("a", 1000L)
        tracker.markUsed()
        // Reopening the keyboard re-observes the identical event: no reshow.
        repeat(3) { assertFalse(tracker.onCopyObserved("a", 1000L)) }
    }
}
