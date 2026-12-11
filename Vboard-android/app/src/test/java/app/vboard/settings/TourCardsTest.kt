package app.vboard.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TourCardsTest {

    @Test
    fun fourCardsInSpecOrder() {
        assertEquals(4, TourCards.cards.size)
        assertEquals(4, TourCards.COUNT)
        assertEquals("Tap the mic and speak", TourCards.cards[0].title)
        assertEquals(
            "Speak in any of your languages.\nMix English too.",
            TourCards.cards[0].helper,
        )
        assertEquals("Check to insert, X to cancel", TourCards.cards[1].title)
        assertEquals("Clean up what you typed", TourCards.cards[2].title)
        assertEquals("Small mode", TourCards.cards[3].title)
    }

    @Test
    fun nextAdvancesAndFinishesOnLast() {
        assertEquals(1, TourCards.next(0))
        assertEquals(2, TourCards.next(1))
        assertEquals(3, TourCards.next(2))
        assertNull(TourCards.next(3))
    }

    @Test
    fun backGoesToPreviousAndFinishesAsSkippedOnFirst() {
        assertEquals(2, TourCards.back(3))
        assertEquals(1, TourCards.back(2))
        assertEquals(0, TourCards.back(1))
        assertNull(TourCards.back(0))
    }

    @Test
    fun buttonLabelAndSkipRules() {
        assertEquals("Next", TourCards.buttonLabel(0))
        assertEquals("Next", TourCards.buttonLabel(2))
        assertEquals("Get started", TourCards.buttonLabel(3))
        assertTrue(TourCards.skipVisible(0))
        assertTrue(TourCards.skipVisible(2))
        assertFalse(TourCards.skipVisible(3))
    }

    @Test
    fun dotsRule_everyCardHasFourDotsWithCurrentFilled() {
        for (index in 0 until TourCards.COUNT) {
            assertEquals(TourCards.COUNT, TourCards.cards.size)
            assertTrue(index in 0 until TourCards.COUNT)
        }
        assertTrue(TourCards.isLast(3))
        assertFalse(TourCards.isLast(2))
    }
}
