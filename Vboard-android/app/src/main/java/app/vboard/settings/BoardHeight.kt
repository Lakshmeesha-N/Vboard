package app.vboard.settings

/**
 * Pure keyboard row-height rules (no Android imports, JVM-testable).
 * Controls the drag-to-size height in dp; single source of truth shared by
 * SettingsStore, KeyboardHeightActivity, SetupSteps/MainActivity, HomeActivity,
 * and KeyboardView.
 */
object BoardHeight {
    const val DEFAULT_DP = 51
    const val MIN_DP = 40
    const val MAX_DP = 70
    const val ROW_COUNT = 5

    fun clamp(dp: Int): Int = dp.coerceIn(MIN_DP, MAX_DP)

    /**
     * Converts a vertical drag delta into a new per-row height in dp.
     * Dragging UP (negative [dragDyPx]) increases height; dragging DOWN decreases it.
     * Divided by [ROW_COUNT] so the top edge tracks the finger 1:1 instead of
     * multiplying movement 5x across the five rows.
     * Non-positive or non-finite [density] returns the clamped [startDp].
     */
    fun fromDrag(startDp: Int, dragDyPx: Float, density: Float): Int {
        val base = clamp(startDp)
        if (density <= 0f || !density.isFinite() || !dragDyPx.isFinite()) return base
        val deltaDp = Math.round(-dragDyPx / (density * ROW_COUNT))
        return clamp(base + deltaDp)
    }

    /** Numbers-only row summary label, e.g. "51 dp". */
    fun summary(dp: Int): String = "${clamp(dp)} dp"
}
