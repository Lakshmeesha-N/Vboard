package app.vboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.vboard.settings.BoardHeight
import app.vboard.settings.SettingsStore

class KeyboardView(context: Context) : LinearLayout(context) {

    interface Listener {
        fun onText(text: String)
        fun onBackspace()
        fun onBackspaceRepeat(): Boolean
        fun onEnter()
        fun onShiftChanged(capsLock: Boolean)
        fun onGlobe()
        fun onSymbolsToggle()
        fun onEmojiClick()
    }

    var listener: Listener? = null
    var topBarListener: TopBarView.Listener? = null
        set(value) {
            field = value
            topBar?.listener = value
        }

    private var topBar: TopBarView? = null

    var minimizeListener: MinimizeModeView.Listener? = null
        set(value) {
            field = value
            minimizeBar?.listener = value
        }

    var onClipboardPick: ((String) -> Unit)? = null
    var onClipboardDelete: ((Int) -> Unit)? = null
    var onClipboardClear: (() -> Unit)? = null
    var onClipboardBack: (() -> Unit)? = null
    var onEmojiPick: ((String) -> Unit)? = null
    var onEmojiTab: ((Int) -> Unit)? = null
    var onEmojiBack: (() -> Unit)? = null
    var onEmojiBackspace: (() -> Unit)? = null
    var onEmojiSectionVisible: ((Int) -> Unit)? = null

    private var minimizeContainer: FrameLayout? = null
    private var minimizeBar: MinimizeModeView? = null
    private var minimized = false
    private var clipboardGrid: ClipboardGridView? = null
    private var clipboardOpen = false
    /** Top-bar height cached while visible; sizes the panel with the rows. */
    private var lastTopBarHeightPx = 0
    private var lastOrientation: Int = Configuration.ORIENTATION_UNDEFINED
    private var emojiGrid: EmojiGridView? = null
    private var emojiOpen = false
    private var pillX = -1
    private var pillY = -1
    private val keyRows = mutableListOf<LinearLayout>()
    private val settingsStore = SettingsStore(context)
    private var lastBuiltRowHeightDp = 0

    private var shiftState = KeyLayouts.ShiftState.OFF
    private var lastShiftTapMs = 0L
    private var symbolsOn = false
    private var symbolsTogglePending = false
    private val symbolsToggleRunnable = Runnable {
        symbolsTogglePending = false
        listener?.onSymbolsToggle()
    }
    private var shiftKey: KeyButton? = null
    private var backspaceKey: KeyButton? = null
    private val letterKeys = mutableListOf<KeyButton>()
    /** Gap-gesture state: pointer id -> key that took the DOWN. Shared by all rows. */
    private val gapTargets = mutableMapOf<Int, KeyButton>()
    private val gapDownMs = mutableMapOf<Int, Long>()

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF17181B.toInt())
        val side = dp(6)
        setPadding(side, dp(6), side, 0)
        TopBarView(context).also {
            it.listener = topBarListener
            it.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(it)
            topBar = it
        }
        MinimizeModeView(context).also {
            it.listener = minimizeListener
            minimizeBar = it
            minimizeContainer = FrameLayout(context).apply {
                visibility = GONE
                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
                addView(it)
            }
            addView(minimizeContainer)
        }
        ClipboardGridView(context).also {
            it.onPick = { text -> onClipboardPick?.invoke(text) }
            it.onDelete = { index -> onClipboardDelete?.invoke(index) }
            it.onClear = { onClipboardClear?.invoke() }
            it.onBack = { onClipboardBack?.invoke() }
            clipboardGrid = it
            addView(it)
        }
        EmojiGridView(context).also {
            it.onPick = { emoji -> onEmojiPick?.invoke(emoji) }
            it.onTab = { index -> onEmojiTab?.invoke(index) }
            it.onBack = { onEmojiBack?.invoke() }
            it.onBackspace = { onEmojiBackspace?.invoke() }
            it.onSectionVisible = { index -> onEmojiSectionVisible?.invoke(index) }
            emojiGrid = it
            addView(it)
        }
        buildRows()
        // Taps landing between rows (or on padding) type the nearest key
        // instead of dying. Keys and bars take their own touches, so this
        // only ever sees the dead areas. In small mode a DOWN outside the
        // pill falls through to the app (handled inside forwardGapTouch).
        setOnTouchListener { _, e ->
            forwardGapTouch(e, nearestAcrossRows(e.x, e.y))
        }
        ViewCompat.setOnApplyWindowInsetsListener(this) { v, insets ->
            // Small mode owns its padding (transparent full layer); touching
            // it here would lift the pill and misplace its touches.
            if (!minimized) {
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(side, dp(6), side, bars.bottom)
            }
            insets
        }
    }

    fun resetShift() {
        shiftState = KeyLayouts.ShiftState.OFF
        lastShiftTapMs = 0L
        refreshShift()
    }

    fun toggleSymbols() {
        symbolsOn = !symbolsOn
        if (symbolsOn) shiftState = KeyLayouts.ShiftState.OFF
        rebuildKeys()
    }

    fun showLetters() {
        if (!symbolsOn) return
        symbolsOn = false
        shiftState = KeyLayouts.ShiftState.OFF
        rebuildKeys()
    }

    private fun rebuildKeys() {
        removeCallbacks(symbolsToggleRunnable)
        symbolsTogglePending = false
        cancelKeyRepeats()
        for (row in keyRows) removeView(row)
        keyRows.clear()
        cancelAllGapTargets()
        letterKeys.clear()
        shiftKey = null
        backspaceKey = null
        buildRows()
        syncMinimizedVisibility()
    }

    fun cancelKeyRepeats() {
        backspaceKey?.stopRepeat()
    }

    /**
     * Rotation with a surviving view: rebuild rows at the new orientation's
     * height. Shift/symbols state lives in fields, so layers survive.
     */
    fun refreshRowHeights() {
        // Spurious resizes (PiP, fullscreen toggle) must not kill the panel:
        // it stays, still exactly keyboard-sized. A real rotation returns
        // to keys.
        val orientation = resources.configuration.orientation
        if (orientation != lastOrientation) {
            lastOrientation = orientation
            clipboardOpen = false
            emojiOpen = false
        }
        rebuildKeys()
        if (clipboardOpen) syncClipboardPanelHeight()
    }

    /** Clears every key highlight and drops gap gestures; safe when idle. */
    fun clearKeyPresses() {
        cancelAllGapTargets()
        for (row in keyRows) {
            for (i in 0 until row.childCount) {
                (row.getChildAt(i) as? KeyButton)?.cancelPress()
            }
        }
    }

    fun showIdleBar() {
        if (minimized) {
            minimizeBar?.showIdle()
            applyMinimizePosition()
        } else {
            topBar?.showIdle()
        }
    }

    fun showRecordingBar() {
        if (minimized) {
            val bar = minimizeBar
            val lp = bar?.layoutParams as? FrameLayout.LayoutParams
            val anchorRight = if (bar != null && lp != null && bar.width > 0) {
                lp.leftMargin + bar.width
            } else {
                -1
            }
            bar?.showRecording()
            if (anchorRight >= 0) minimizeContainer?.post { anchorRecordingLeft(anchorRight) }
        } else {
            topBar?.showRecording()
        }
    }

    fun showProcessingBar() {
        if (minimized) {
            minimizeBar?.showProcessing()
            applyMinimizePosition()
        } else {
            topBar?.showProcessing()
        }
    }

    fun showAgentWorkingBar() {
        if (minimized) minimizeBar?.showIdle() else topBar?.showAgentWorking()
    }

    fun setRecordingAmplitude(raw: Float) {
        if (minimized) minimizeBar?.setAmplitude(raw) else topBar?.setAmplitude(raw)
    }

    fun setUndoVisible(visible: Boolean) {
        if (!minimized) topBar?.setUndoVisible(visible)
    }

    /** Hides keys and top bar; only the pill shows, pinned to the right edge. */
    fun showMinimized() {
        clearKeyPresses()
        minimized = true
        syncMinimizedVisibility()
    }

    /** Restores keys and top bar; the pill hides. */
    fun showFullKeyboard() {
        clearKeyPresses()
        minimized = false
        syncMinimizedVisibility()
        showIdleBar()
    }

    fun isMinimized(): Boolean = minimized

    /** Clipboard grid replaces the whole keyboard (keys + top bar). */
    fun showClipboardPanel(items: List<String>) {
        if (minimized) return
        clearKeyPresses()
        // The bar is still measured on screen: cache it for panel sizing.
        (topBar?.measuredHeight ?: 0).takeIf { it > 0 }?.let { lastTopBarHeightPx = it }
        // Size first, while rows are still up and measured; flag after.
        syncClipboardPanelHeight()
        clipboardOpen = true
        emojiOpen = false
        clipboardGrid?.setItems(items)
        syncMinimizedVisibility()
    }

    fun hideClipboardPanel() {
        clipboardOpen = false
        // Back to the plain keyboard: keys plus the idle bar with the tools
        // row closed, exactly as before the grid button was tapped.
        topBar?.closeTools()
        syncMinimizedVisibility()
    }

    fun updateClipboardPanel(items: List<String>) {
        if (!clipboardOpen) return
        clipboardGrid?.setItems(items)
    }

    fun isClipboardPanelOpen(): Boolean = clipboardOpen

    /** Emoji grid replaces the key rows; the top bar stays visible. */
    fun showEmojiPanel(sections: List<EmojiGridView.EmojiSection>, selected: Int) {
        if (minimized) return
        clearKeyPresses()
        clipboardOpen = false
        emojiOpen = true
        emojiGrid?.setSections(sections, selected)
        syncEmojiPanelHeight()
        syncMinimizedVisibility()
    }

    fun hideEmojiPanel() {
        emojiOpen = false
        // Back to the plain keyboard: keys plus the idle bar with the tools
        // row closed, exactly as before the emoji key was tapped.
        topBar?.closeTools()
        syncMinimizedVisibility()
    }

    fun updateEmojiPanel(sections: List<EmojiGridView.EmojiSection>, selected: Int) {
        if (!emojiOpen) return
        emojiGrid?.setSections(sections, selected)
    }

    fun isEmojiPanelOpen(): Boolean = emojiOpen

    /**
     * Caps the panel at half the screen (keyboard size): with all rows gone,
     * a weighted panel would stretch to the full window height.
     */
    private fun syncEmojiPanelHeight() {
        val grid = emojiGrid ?: return
        val lp = grid.layoutParams as? LayoutParams ?: return
        lp.height = (resources.displayMetrics.heightPixels * EMOJI_PANEL_FRACTION).toInt()
        lp.weight = 0f
        grid.layoutParams = lp
    }

    /**
     * Sizes the panel to the real keyboard height: rows + bar + padding.
     * Never the window height, which overshoots, and never cached pixels,
     * which go stale on rotation.
     */
    private fun syncClipboardPanelHeight() {
        val grid = clipboardGrid ?: return
        val lp = grid.layoutParams as? LayoutParams ?: return
        lp.height = keyboardHeightPx()
        lp.weight = 0f
        grid.layoutParams = lp
    }

    /** Keyboard height minus one strip: provably inside, never above the top edge. */
    private fun keyboardHeightPx(): Int {
        // Live-measured parts while keys are up: exact, no assumptions.
        if (!clipboardOpen) {
            val total = keyRows.sumOf { it.measuredHeight } +
                (topBar?.measuredHeight ?: 0) + paddingTop + paddingBottom
            if (total > 0) return total - stripPx()
        }
        // Formula fallback (rotation with panel open, pre-layout): deterministic.
        // Keys carry 2dp top+bottom margins inside each row.
        val rowsPx = KEY_ROW_COUNT * stripPx()
        val barPx = lastTopBarHeightPx.takeIf { it > 0 }
            ?: (topBar?.measuredHeight ?: 0).takeIf { it > 0 }
            ?: dp(EST_TOPBAR_HEIGHT_DP)
        return rowsPx + barPx + paddingTop + paddingBottom - stripPx()
    }

    /** One key-strip height: the deliberate undershoot keeping the panel inside. */
    private fun stripPx(): Int = dp(keyRowHeightDp()) + dp(2) * 2

    fun setMinimizeOrientation(value: MinimizePolicy.Orientation) {
        minimizeBar?.setOrientation(value)
        // The wider face must not hang off-screen; pull it back inside.
        minimizeContainer?.post { clampMinimizePosition() }
    }

    private fun syncMinimizedVisibility() {
        if (minimized) {
            // Transparent full-height layer: no dark band, the app keeps its
            // size behind it, and only the pill is touchable via insets.
            setBackgroundColor(0x00000000.toInt())
            setPadding(0, 0, 0, 0)
            minimumHeight = resources.displayMetrics.heightPixels
        } else {
            val side = dp(6)
            setBackgroundColor(0xFF17181B.toInt())
            setPadding(side, dp(6), side, 0)
            minimumHeight = 0
        }
        topBar?.visibility = if (minimized || clipboardOpen || emojiOpen) GONE else VISIBLE
        minimizeContainer?.visibility = if (minimized) VISIBLE else GONE
        for (row in keyRows) row.visibility = if (minimized || clipboardOpen || emojiOpen) GONE else VISIBLE
        clipboardGrid?.visibility = if (clipboardOpen && !minimized) VISIBLE else GONE
        emojiGrid?.visibility = if (emojiOpen && !minimized) VISIBLE else GONE
        // Coming back to full keys must re-apply the navigation-bar bottom
        // padding at once; nothing else re-sends insets on this path.
        if (!minimized) refreshInsets()
    }

    /** Current pill top-left in px; (-1, -1) means never placed. */
    fun minimizePosition(): Pair<Int, Int> = pillX to pillY

    /** Restores a saved position once laid out; ignored when never placed. */
    fun setMinimizePosition(x: Int, y: Int) {
        pillX = x
        pillY = y
        // A saved portrait position can sit off-screen after rotation; clamp
        // at apply time, when the new orientation's size is known.
        minimizeContainer?.post { clampMinimizePosition() }
    }

    /**
     * Rotation while minimized: re-measure the full-height layer and pull
     * the pill back on-screen. No-op in full mode.
     */
    fun refreshMinimizedLayout() {
        if (!minimized) return
        minimumHeight = resources.displayMetrics.heightPixels
        minimizeContainer?.post { clampMinimizePosition() }
    }

    /** First open: right edge, vertically centered. */
    fun defaultMinimizePosition() {
        minimizeContainer?.post {
            val container = minimizeContainer ?: return@post
            val bar = minimizeBar ?: return@post
            pillX = (container.width - bar.width).coerceAtLeast(0)
            pillY = (container.height - bar.height).coerceAtLeast(0) / 2
            applyMinimizePosition()
        }
    }

    /** Nudges the pill by a drag delta, clamped inside the screen. */
    fun moveMinimizeBy(dx: Int, dy: Int) {
        if (pillX < 0 || pillY < 0) {
            val container = minimizeContainer
            val bar = minimizeBar
            if (container != null && bar != null && container.width > 0 && bar.width > 0) {
                pillX = (container.width - bar.width).coerceAtLeast(0)
                pillY = (container.height - bar.height).coerceAtLeast(0) / 2
            } else {
                defaultMinimizePosition()
                return
            }
        }
        pillX += dx
        pillY += dy
        clampMinimizePosition()
    }

    /** Pulls the pill back inside the screen; call after size changes. */
    private fun clampMinimizePosition() {
        if (pillX < 0 || pillY < 0) return
        val clamped = MinimizePolicy.clampPosition(
            pillX,
            pillY,
            (minimizeContainer?.width ?: 0) - (minimizeBar?.width ?: 0),
            (minimizeContainer?.height ?: 0) - (minimizeBar?.height ?: 0),
        )
        pillX = clamped.first
        pillY = clamped.second
        applyMinimizePosition()
    }

    /**
     * Recording bar grows leftward from the idle pill's right edge and stays
     * on screen; the idle position restores when it returns to idle.
     */
    private fun anchorRecordingLeft(anchorRight: Int) {
        val bar = minimizeBar ?: return
        val lp = bar.layoutParams as? FrameLayout.LayoutParams ?: return
        if (bar.width <= 0) return
        val maxLeft = ((minimizeContainer?.width ?: 0) - bar.width).coerceAtLeast(0)
        lp.leftMargin = MinimizePolicy.anchorRecordingLeft(anchorRight, bar.width, maxLeft)
        bar.layoutParams = lp
    }

    private fun applyMinimizePosition() {
        val bar = minimizeBar ?: return
        val lp = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        )
        lp.leftMargin = pillX.coerceAtLeast(0)
        lp.topMargin = pillY.coerceAtLeast(0)
        bar.layoutParams = lp
    }

    /** Pill bounds in window coordinates for the touchable-region inset. */
    fun minimizeTouchableRect(): Rect? {
        if (!minimized) return null
        val bar = minimizeBar ?: return null
        if (bar.visibility != VISIBLE || bar.width <= 0 || bar.height <= 0) return null
        // Window coordinates, not screen: the inset region is window-relative
        // and a status-bar-sized offset kills the short horizontal pill.
        val loc = IntArray(2)
        bar.getLocationInWindow(loc)
        return Rect(loc[0], loc[1], loc[0] + bar.width, loc[1] + bar.height)
    }

    fun showSuggestions(words: List<String>) {
        topBar?.showSuggestions(words)
    }

    fun clearSuggestions() {
        topBar?.clearSuggestions()
    }

    fun setOnSuggestionPick(onPick: ((String) -> Unit)?) {
        topBar?.setOnSuggestionPick(onPick)
    }

    fun showClipChip(preview: String, full: String) {
        topBar?.showClipChip(preview, full)
    }

    fun clearClipChip() {
        topBar?.clearClipChip()
    }

    fun showStripStatus(text: String) {
        topBar?.showStripStatus(text)
    }

    fun clearStripStatus() {
        topBar?.clearStripStatus()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ViewCompat.requestApplyInsets(this)
    }

    fun refreshInsets() {
        // Surviving IME views pick up height changes on the next keyboard show.
        val wanted = keyRowHeightDp()
        if (lastBuiltRowHeightDp != 0 && wanted != lastBuiltRowHeightDp) {
            rebuildKeys()
            if (clipboardOpen) syncClipboardPanelHeight()
        }
        ViewCompat.requestApplyInsets(this)
    }

    private fun buildRows() {
        // Landscape screens are short: shrink the rows so the whole keyboard
        // fits in about 60% of the screen height instead of covering it.
        val rowH = keyRowHeightDp()
        lastBuiltRowHeightDp = rowH
        addRow(KeyLayouts.NumberRow.map { label -> KeySpec(label, 1f, false) { onLetter(label) } }, rowH)
        val topLabels = if (symbolsOn) KeyLayouts.SymbolRowTop else KeyLayouts.RowTop
        val midLabels = if (symbolsOn) KeyLayouts.SymbolRowMiddle else KeyLayouts.RowMiddle
        val botLabels = if (symbolsOn) KeyLayouts.SymbolRowBottom else KeyLayouts.RowBottom
        val letterLayer = !symbolsOn
        addRow(topLabels.map { label -> KeySpec(label, 1f, false, isLetter = letterLayer) { onLetter(label) } }, rowH)
        addRow(midLabels.map { label -> KeySpec(label, 1f, false, isLetter = letterLayer) { onLetter(label) } }, rowH)

        val bottomRow = mutableListOf<KeySpec>()
        bottomRow += KeySpec(KeyLayouts.SHIFT_LABEL, 1.5f, true) { onShiftTap() }
        botLabels.forEach { label ->
            bottomRow += KeySpec(label, 1f, false, isLetter = letterLayer) { onLetter(label) }
        }
        bottomRow += KeySpec(
            KeyLayouts.BACKSPACE_LABEL, 1.5f, true,
            repeatOnHold = true,
            onRepeat = { listener?.onBackspaceRepeat() == true },
        ) { listener?.onBackspace() }
        val shiftRow = addRow(bottomRow, rowH)
        shiftKey = shiftRow.first()
        backspaceKey = shiftRow.last()
        refreshShift()

        addRow(
            listOf(
                KeySpec(
                    if (symbolsOn) KeyLayouts.KEY_ABC else KeyLayouts.KEY_SYMBOLS,
                    1.2f, true,
                ) { onSymbolsTap() },
                KeySpec(KeyLayouts.KEY_COMMA, 0.9f, false) { onLetter(",") },
                KeySpec("", 0.9f, false, icon = EmojiIconDrawable(context)) { listener?.onEmojiClick() },
                KeySpec(
                    KeyLayouts.SPACE_LABEL, 4.2f, true, smallText = true,
                    fireOnDown = false,
                    onLongPress = { listener?.onGlobe() },
                ) { onLetter(" ") },
                KeySpec(KeyLayouts.KEY_PERIOD, 0.9f, false) { onLetter(".") },
                KeySpec(KeyLayouts.ENTER_LABEL, 1.6f, true, enterKey = true) { listener?.onEnter() },
            ),
            rowH,
        )
    }

    private fun onLetter(base: String) {
        listener?.onText(KeyLayouts.applyCaps(base, KeyLayouts.shiftShowsUppercase(shiftState)))
        // One-shot shift is consumed by the next letter only; space and
        // punctuation leave it armed.
        if (shiftState == KeyLayouts.ShiftState.SINGLE && base.length == 1 && base[0].isLetter()) {
            shiftState = KeyLayouts.ShiftState.OFF
            refreshShift()
        }
    }

    private fun onShiftTap() {
        if (symbolsOn) return
        val now = SystemClock.uptimeMillis()
        val withinWindow = now - lastShiftTapMs <= KeyLayouts.DOUBLE_TAP_TIMEOUT_MS
        lastShiftTapMs = now
        shiftState = KeyLayouts.nextShiftState(shiftState, withinWindow)
        refreshShift()
    }

    /**
     * The toggle rebuild destroys the pressed key in the same frame, so its
     * highlight would never paint. Wait one short beat so the tap visibly
     * lights the key up, then swap layers. Double-taps while one is pending
     * are ignored (single-flight).
     */
    private fun onSymbolsTap() {
        if (symbolsTogglePending) return
        symbolsTogglePending = true
        postDelayed(symbolsToggleRunnable, SYMBOLS_TOGGLE_DELAY_MS)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(symbolsToggleRunnable)
        symbolsTogglePending = false
        gapTargets.clear()
        super.onDetachedFromWindow()
    }

    /** Auto-caps (sentence start): arms one-shot shift when currently off. */
    fun setShiftSingle() {
        if (symbolsOn || shiftState != KeyLayouts.ShiftState.OFF) return
        lastShiftTapMs = 0L
        shiftState = KeyLayouts.ShiftState.SINGLE
        refreshShift()
    }

    /** Backspace cancels a pending one-shot shift; caps lock survives. */
    fun clearOneShotShift() {
        if (shiftState != KeyLayouts.ShiftState.SINGLE) return
        shiftState = KeyLayouts.ShiftState.OFF
        refreshShift()
    }

    private fun refreshShift() {
        val key = shiftKey ?: return
        val upper = KeyLayouts.shiftShowsUppercase(shiftState)
        // Monochrome states, same glyph, no new colors: off is the plain
        // outline arrow; armed/locked is bold (filled look); caps lock adds
        // a small underline bar. Letter case updates on the same frame.
        key.paint.isFakeBoldText = upper
        key.paintFlags = if (shiftState == KeyLayouts.ShiftState.CAPS) {
            key.paintFlags or Paint.UNDERLINE_TEXT_FLAG
        } else {
            key.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        }
        key.text = KeyLayouts.SHIFT_LABEL
        key.setCapsOn(upper)
        key.isSelected = shiftState == KeyLayouts.ShiftState.CAPS
        // Capitals render at the original label size (23sp); lowercase keeps
        // the +2sp bump (25sp). The toggle already relabels every key on this
        // frame, so typing itself costs no extra layout pass.
        val letterSp = if (upper) KEY_LABEL_SP else KEY_LETTER_SP
        letterKeys.forEach {
            it.text = KeyLayouts.applyCaps(it.tag as String, upper)
            it.setTextSize(TypedValue.COMPLEX_UNIT_SP, letterSp)
        }
        listener?.onShiftChanged(shiftState == KeyLayouts.ShiftState.CAPS)
    }

    private data class KeySpec(
        val label: String,
        val weight: Float,
        val modifier: Boolean,
        val smallText: Boolean = false,
        val enterKey: Boolean = false,
        val isLetter: Boolean = false,
        val fireOnDown: Boolean = true,
        val repeatOnHold: Boolean = false,
        val icon: Drawable? = null,
        val onLongPress: (() -> Unit)? = null,
        val onRepeat: (() -> Boolean)? = null,
        val action: () -> Unit,
    )

    private fun addRow(keys: List<KeySpec>, heightDp: Int = BoardHeight.DEFAULT_DP): List<KeyButton> {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        val buttons = mutableListOf<KeyButton>()
        keys.forEach { spec ->
            val key = KeyButton(context).apply {
                val icon = spec.icon
                if (icon != null) {
                    text = ""
                    // Foreground + CENTER gravity: a compound drawable would
                    // stick to the left edge, but the icon must sit centered.
                    foreground = icon
                    foregroundGravity = Gravity.CENTER
                } else {
                    text = spec.label
                }
                setModifier(spec.modifier)
                gravity = Gravity.CENTER
                setTextSize(
                    TypedValue.COMPLEX_UNIT_SP,
                    when {
                        spec.smallText -> KEY_SPACE_LABEL_SP
                        spec.modifier -> KEY_MODIFIER_LABEL_SP
                        spec.isLetter -> KEY_LETTER_SP
                        else -> KEY_LABEL_SP
                    }
                )
                if (spec.enterKey) setTextColor(0xFF7DD3FC.toInt()) else setTextColor(0xFFFFFFFF.toInt())
                onKeyDown = spec.action
                onLongPress = spec.onLongPress
                fireOnDown = spec.fireOnDown
                repeatOnHold = spec.repeatOnHold
                onRepeat = spec.onRepeat
                if (spec.isLetter) tag = spec.label
                val margin = dp(2)
                layoutParams = LayoutParams(0, dp(heightDp), spec.weight).apply {
                    setMargins(margin, margin, margin, margin)
                }
            }
            if (spec.isLetter) letterKeys += key
            row.addView(key)
            buttons += key
        }
        // Taps landing in the margins between keys type the nearer key
        // instead of dying. Key touches never reach here, so this only
        // ever sees the dead areas; KeyButton ignores coordinates, so the
        // raw event can be forwarded as-is.
        row.setOnTouchListener { _, e ->
            forwardGapTouch(e, nearestInRow(buttons, e.getX(e.actionIndex)))
        }
        addView(row)
        keyRows += row
        return buttons
    }

    /**
     * Routes one gap-tap event to the key that took its DOWN. An UP for an
     * unknown pointer belongs to another view, so it is never stolen; that
     * plus the key's own DOWN guard closes the stuck-highlight race.
     */
    private fun forwardGapTouch(event: MotionEvent, key: KeyButton?): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                // In small mode a tap outside the pill falls through to the app.
                // With either panel open, dead-area taps die here so no
                // key can fire from behind the panel.
                if (minimized || clipboardOpen || emojiOpen) return false
                val target = key ?: return true
                sweepStaleGapTargets()
                try {
                    val id = event.getPointerId(event.actionIndex)
                    gapTargets[id] = target
                    gapDownMs[id] = SystemClock.uptimeMillis()
                } catch (_: Exception) {
                    return true
                }
                target.dispatchTouchEvent(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> return ownsGapPointer(event)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val target = removeGapTarget(event) ?: return false
                target.dispatchTouchEvent(event)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelAllGapTargets()
                return true
            }
        }
        return false
    }

    private fun ownsGapPointer(event: MotionEvent): Boolean =
        try {
            gapTargets.containsKey(event.getPointerId(event.actionIndex))
        } catch (_: Exception) {
            false
        }

    private fun removeGapTarget(event: MotionEvent): KeyButton? =
        try {
            val id = event.getPointerId(event.actionIndex)
            gapDownMs.remove(id)
            gapTargets.remove(id)
        } catch (_: Exception) {
            null
        }

    /** Cancels gap gestures whose UP never arrived; heals the stuck highlight. */
    private fun sweepStaleGapTargets() {
        val now = SystemClock.uptimeMillis()
        gapDownMs.filterValues { now - it > GAP_STALE_MS }.keys.toList().forEach { id ->
            gapTargets.remove(id)?.cancelPress()
            gapDownMs.remove(id)
        }
    }

    private fun cancelAllGapTargets() {
        gapTargets.values.forEach { it.cancelPress() }
        gapTargets.clear()
        gapDownMs.clear()
    }

    /** Nearest key to a horizontal gap tap; ties go to the earlier key. */
    private fun nearestInRow(keys: List<KeyButton>, x: Float): KeyButton {
        // Only runs on gap taps, so two tiny lists here cost nothing.
        val index = KeyLayouts.nearestKeyIndex(
            keys.map { it.left },
            keys.map { it.right },
            x.toInt(),
        )
        return keys[index]
    }

    /** Nearest key to a between-rows tap, measured in this view's coords. */
    private fun nearestAcrossRows(x: Float, y: Float): KeyButton? {
        // Only runs on gap taps, so these lists cost nothing.
        val keys = mutableListOf<KeyButton>()
        val lefts = mutableListOf<Int>()
        val tops = mutableListOf<Int>()
        val rights = mutableListOf<Int>()
        val bottoms = mutableListOf<Int>()
        keyRows.forEach { row ->
            for (i in 0 until row.childCount) {
                val key = row.getChildAt(i) as? KeyButton ?: continue
                keys += key
                lefts += row.left + key.left
                tops += row.top + key.top
                rights += row.left + key.right
                bottoms += row.top + key.bottom
            }
        }
        if (keys.isEmpty()) return null
        return keys[KeyLayouts.nearestKeyIndex2D(lefts, tops, rights, bottoms, x.toInt(), y.toInt())]
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /**
     * Key row height for the current orientation. Portrait returns the user's
     * stored height (default 51dp); landscape screens are short, so rows shrink
     * to fit five of them plus the top bar in about 60% of the screen height,
     * capped by the user's preferred height and floored for tappability.
     */
    private fun keyRowHeightDp(): Int {
        val preferred = settingsStore.getKeyboardHeightDp()
        if (resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            return preferred
        }
        val screenDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        return ((screenDp * LANDSCAPE_HEIGHT_FRACTION - LANDSCAPE_RESERVE_DP) / KEY_ROW_COUNT)
            .toInt()
            .coerceIn(MIN_LANDSCAPE_ROW_DP, preferred)
    }

    companion object {
        /** Key rows on screen: number, top, middle, bottom, space. */
        private const val KEY_ROW_COUNT = 5
        /** Landscape keyboard target: about 60% of the screen height. */
        private const val LANDSCAPE_HEIGHT_FRACTION = 0.6f
        /**
         * Non-row vertical cost in dp: top bar (~46) + keyboard top padding
         * (6) + row top/bottom margins (5 rows x 4).
         */
        private const val LANDSCAPE_RESERVE_DP = 72
        /** Shortest usable landscape row; below this keys get hard to tap. */
        private const val MIN_LANDSCAPE_ROW_DP = 28
        /** Beat between ?123/ABC tap highlight and the layer swap. */
        private const val SYMBOLS_TOGGLE_DELAY_MS = 120L
        /** Gap DOWN older than this with no UP is a lost gesture; healed on next DOWN. */
        private const val GAP_STALE_MS = 3000L
        /** Emoji panel height as a screen fraction: keyboard-sized, never full-screen. */
        private const val EMOJI_PANEL_FRACTION = 0.5f
        /** Top-bar height fallback for panel sizing, used only before first measure. */
        private const val EST_TOPBAR_HEIGHT_DP = 48
        // Letters-only bump for visibility (+2sp over the shared label size).
        // Numbers, symbols (?123 layer), comma/period use KEY_LABEL_SP;
        // modifiers (?123/ABC, Shift, Backspace, Enter) use
        // KEY_MODIFIER_LABEL_SP; spacebar stays smallest. Single a-z glyphs
        // still fit at 25sp in the unchanged 51dp keys with 2dp margins, so
        // heights/widths/spacing/layout are untouched. Pressed backgrounds
        // and the KeyButton touch path are untouched, so highlight colour
        // and typing speed are unchanged.
        private const val KEY_LABEL_SP = 23f
        private const val KEY_LETTER_SP = 25f
        private const val KEY_MODIFIER_LABEL_SP = 21f
        private const val KEY_SPACE_LABEL_SP = 14f
    }
}
