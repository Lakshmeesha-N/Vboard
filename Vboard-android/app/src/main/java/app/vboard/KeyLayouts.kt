package app.vboard

object KeyLayouts {
    val NumberRow = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    val RowTop = listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P")
    val RowMiddle = listOf("A", "S", "D", "F", "G", "H", "J", "K", "L")
    val RowBottom = listOf("Z", "X", "C", "V", "B", "N", "M")

    /** Symbols layer rows; counts mirror the letter rows so weights stay identical. */
    val SymbolRowTop = listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")")
    val SymbolRowMiddle = listOf("!", "\"", "'", ":", ";", "/", "?", "_", "=")
    val SymbolRowBottom = listOf("<", ">", "{", "}", "[", "]", "~")

    const val KEY_SHIFT = "SHIFT"
    const val KEY_BACKSPACE = "BACKSPACE"
    const val KEY_SYMBOLS = "?123"
    const val KEY_ABC = "ABC"
    const val KEY_COMMA = ","
    const val KEY_SPACE = "SPACE"
    const val KEY_PERIOD = "."
    const val KEY_ENTER = "ENTER"

    const val SPACE_LABEL = ""
    const val SHIFT_LABEL = "⇧"
    const val CAPS_LABEL = "⇪"
    const val BACKSPACE_LABEL = "⌫"
    const val ENTER_LABEL = "⏎"

    /** Toggle caps mapping kept pure for JVM tests; non-letters pass through. */
    fun applyCaps(base: String, capsOn: Boolean): String {
        if (base.length == 1 && base[0].isLetter()) {
            return if (capsOn) base.uppercase() else base.lowercase()
        }
        return base
    }

    /** Gboard-style three-state shift kept pure for JVM tests. */
    enum class ShiftState { OFF, SINGLE, CAPS }

    /** Two taps within this window lock caps; a lone tap is one-shot shift. */
    const val DOUBLE_TAP_TIMEOUT_MS = 300L

    /**
     * Pure shift-tap transition: OFF always arms one-shot; SINGLE locks when
     * the tap lands inside the double-tap window, otherwise disarms; CAPS
     * always disarms. Letter keys consume SINGLE (see KeyboardView).
     */
    fun nextShiftState(current: ShiftState, withinDoubleTap: Boolean): ShiftState = when (current) {
        ShiftState.OFF -> ShiftState.SINGLE
        ShiftState.SINGLE -> if (withinDoubleTap) ShiftState.CAPS else ShiftState.OFF
        ShiftState.CAPS -> ShiftState.OFF
    }

    /** Uppercase key display whenever shift is armed or locked. */
    fun shiftShowsUppercase(state: ShiftState): Boolean = state != ShiftState.OFF

    private val SentenceEndBeforeCursor = Regex("[.!?…][\"'”’)\\]]?\\s+$")

    /**
     * Auto-caps rule (Gboard-like): empty box, fresh line, or cursor sitting
     * after sentence-ending punctuation plus space. Takes only the tail
     * before the cursor; never logs or stores it.
     */
    fun sentenceNeedsCaps(textBeforeCursor: String): Boolean =
        textBeforeCursor.isEmpty() ||
            textBeforeCursor.endsWith("\n") ||
            SentenceEndBeforeCursor.containsMatchIn(textBeforeCursor)

    /**
     * Gap-tap retarget kept pure for JVM tests: index of the key whose span
     * contains x, else the nearest span by edge distance. Spans must be in
     * layout order; ties go to the earlier key.
     */
    fun nearestKeyIndex(lefts: List<Int>, rights: List<Int>, x: Int): Int {
        var best = 0
        var bestDist = Int.MAX_VALUE
        lefts.indices.forEach { i ->
            val d = when {
                x < lefts[i] -> lefts[i] - x
                x > rights[i] -> x - rights[i]
                else -> 0
            }
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    /**
     * 2D version for taps between rows: index of the key whose rect contains
     * the point, else the nearest rect by squared edge distance. Rect lists
     * must share one order; ties go to the earlier key.
     */
    fun nearestKeyIndex2D(
        lefts: List<Int>,
        tops: List<Int>,
        rights: List<Int>,
        bottoms: List<Int>,
        x: Int,
        y: Int,
    ): Int {
        var best = 0
        var bestDist = Int.MAX_VALUE
        lefts.indices.forEach { i ->
            val dx = when {
                x < lefts[i] -> lefts[i] - x
                x > rights[i] -> x - rights[i]
                else -> 0
            }
            val dy = when {
                y < tops[i] -> tops[i] - y
                y > bottoms[i] -> y - bottoms[i]
                else -> 0
            }
            val d = dx * dx + dy * dy
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    enum class EnterBehavior { NEW_LINE, EDITOR_ACTION, KEY_EVENT }

    // Mirrors of EditorInfo.IME_ACTION_* ids so the decision stays JVM-testable
    // without Android classes. Values match android.view.inputmethod.EditorInfo.
    const val IME_ACTION_UNSPECIFIED_ID = 0
    const val IME_ACTION_NONE_ID = 1

    /**
     * Pure Enter-key policy: NO_ENTER_ACTION always inserts a newline; a real
     * action (GO, SEARCH, SEND, NEXT, DONE, PREVIOUS) tries the editor action
     * first; with no action (NONE, UNSPECIFIED) multi-line fields get a
     * newline and single-line fields get a physical Enter key event.
     */
    fun decideEnterBehavior(isMultiLine: Boolean, imeActionId: Int, noEnterAction: Boolean): EnterBehavior = when {
        noEnterAction -> EnterBehavior.NEW_LINE
        imeActionId != IME_ACTION_UNSPECIFIED_ID && imeActionId != IME_ACTION_NONE_ID -> EnterBehavior.EDITOR_ACTION
        isMultiLine -> EnterBehavior.NEW_LINE
        else -> EnterBehavior.KEY_EVENT
    }

    /** Pure hold-to-repeat timing so the policy is JVM-testable without Android. */
    object RepeatTiming {
        const val INITIAL_DELAY_MS = 400L
        const val INTERVAL_MS = 50L

        fun delayForTick(tickIndex: Int): Long = if (tickIndex == 0) INITIAL_DELAY_MS else INTERVAL_MS

        fun shouldContinue(hasTextBeforeCursor: Boolean): Boolean = hasTextBeforeCursor
    }
}
