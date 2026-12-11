package app.vboard.settings

/**
 * Pure tour content + navigation rules (no Android imports, JVM-tested).
 * Four swipeable cards in fixed order; adding or removing a card is one
 * list entry. Indexes are 0-based; [next]/[back] return null when the tour
 * should finish ([back] on card 0 finishes as skipped).
 * Never holds typed text — titles/helpers are static strings only.
 */
object TourCards {

    data class Card(
        val title: String,
        val helper: String,
    )

    val cards: List<Card> = listOf(
        Card(
            "Tap the mic and speak",
            "Speak in any of your languages.\nMix English too.",
        ),
        Card(
            "Check to insert, X to cancel",
            "Tap the check to add clean text.\nTap X to throw it away.",
        ),
        Card(
            "Clean up what you typed",
            "Tap the ring to fix and polish your text.",
        ),
        Card(
            "Small mode",
            "Shrink the keyboard to a floating pill. Drag it anywhere.",
        ),
    )

    const val COUNT: Int = 4
    const val LAST_INDEX: Int = COUNT - 1

    /** Next card index, or null when the tour is complete. */
    fun next(index: Int): Int? =
        if (index < LAST_INDEX) index + 1 else null

    /** Previous card index, or null when Back on card 0 finishes as skipped. */
    fun back(index: Int): Int? =
        if (index > 0) index - 1 else null

    fun isLast(index: Int): Boolean = index == LAST_INDEX

    fun buttonLabel(index: Int): String =
        if (isLast(index)) "Get started" else "Next"

    /** Skip is shown on cards 1-3 only, never on the last card. */
    fun skipVisible(index: Int): Boolean = index in 0 until LAST_INDEX
}
