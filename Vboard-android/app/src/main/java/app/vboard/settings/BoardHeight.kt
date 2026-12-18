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

    fun clamp(dp: Int): Int = dp.coerceIn(MIN_DP, MAX_DP)

    /**
     * Converts a vertical drag delta into a new row height in dp.
     * Dragging DOWN (positive [dragDyPx]) increases height; dragging UP decreases it.
     * Non-positive or non-finite [density] returns the clamped [startDp].
     */
    fun fromDrag(startDp: Int, dragDyPx: Float, density: Float): Int {
        val base = clamp(startDp)
        if (density <= 0f || !density.isFinite() || !dragDyPx.isFinite()) return base
        val deltaDp = Math.round(dragDyPx / density)
        return clamp(base + deltaDp)
    }

    /** Numbers-only row summary label, e.g. "51 dp". */
    fun summary(dp: Int): String = "${clamp(dp)} dp"
}
