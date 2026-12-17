package app.vboard.suggest

import android.content.Context
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Three-slot English word suggestion strip for the idle top bar.
 * GONE whenever it holds no words; taps report the picked word.
 * Android view code only — ranking lives in [Suggester].
 */
class SuggestionStripView(context: Context) : LinearLayout(context) {

    /** Called with the tapped word on ACTION_DOWN. */
    var onPick: ((String) -> Unit)? = null

    /** Called with the full copied text when the clipboard chip is tapped. */
    var onClipPick: ((String) -> Unit)? = null

    /** Called when the status line (error/limit message) is tapped. */
    var onStatusTap: (() -> Unit)? = null

    private var clipFull: String? = null
    private var clipView: LinearLayout? = null
    private var clipText: TextView? = null
    private var statusView: TextView? = null

    private val slots = ArrayList<TextView>(MAX_SLOTS)
    private val dividers = ArrayList<View>(MAX_SLOTS - 1)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = GONE
        isFocusable = false
        repeat(MAX_SLOTS) { index ->
            TextView(context).apply {
                gravity = Gravity.CENTER
                setTextColor(0xFFFFFFFF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, SUGGESTION_TEXT_SP)
                maxLines = 1
                isSingleLine = true
                ellipsize = android.text.TextUtils.TruncateAt.END
                isFocusable = false
                isClickable = true
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                arm(this)
                addView(this)
                slots += this
            }
            if (index < MAX_SLOTS - 1) {
                View(context).apply {
                    setBackgroundColor(DIVIDER_COLOR.toInt())
                    visibility = GONE
                    isFocusable = false
                    layoutParams = LayoutParams(dp(DIVIDER_WIDTH_DP), dp(DIVIDER_HEIGHT_DP))
                    addView(this)
                    dividers += this
                }
            }
        }
    }

    /** Shows up to [MAX_SLOTS] words; empty hides the whole strip. */
    fun setSuggestions(words: List<String>) {
        hideClipRow()
        hideStatusRow()
        val shown = words.take(MAX_SLOTS)
        for (i in slots.indices) {
            val slot = slots[i]
            if (i < shown.size) {
                slot.text = shown[i]
                slot.visibility = VISIBLE
            } else {
                slot.text = ""
                slot.visibility = GONE
            }
        }
        // A divider shows only between two visible slots; all hide with the strip.
        for (i in dividers.indices) {
            dividers[i].visibility = if (i + 1 < shown.size) VISIBLE else GONE
        }
        visibility = if (shown.isEmpty()) GONE else VISIBLE
    }

    fun clear() {
        hideClipRow()
        hideStatusRow()
        for (slot in slots) {
            slot.text = ""
            slot.visibility = GONE
        }
        for (divider in dividers) divider.visibility = GONE
        visibility = GONE
    }

    /**
     * Clipboard chip: one-line preview with icon, replacing suggestions.
     * Tap reports the full text via [onClipPick]; display truncates only.
     */
    fun showClipChip(preview: String, full: String) {
        hideStatusRow()
        for (slot in slots) {
            slot.text = ""
            slot.visibility = GONE
        }
        for (divider in dividers) divider.visibility = GONE
        clipFull = full
        ensureClipView().visibility = VISIBLE
        clipText?.text = preview
        visibility = VISIBLE
    }

    fun clearClipChip() {
        hideClipRow()
        if (slots.all { it.visibility == GONE }) visibility = GONE
    }

    private fun hideClipRow() {
        clipFull = null
        clipView?.visibility = GONE
    }

    /**
     * Single-line status (error/limit message), replacing suggestions and any
     * chip. Only one strip state is ever visible; tap reports via
     * [onStatusTap] (the service decides retry vs dismiss).
     */
    fun showStatus(text: String) {
        for (slot in slots) {
            slot.text = ""
            slot.visibility = GONE
        }
        for (divider in dividers) divider.visibility = GONE
        hideClipRow()
        ensureStatusView().visibility = VISIBLE
        statusView?.text = text
        visibility = VISIBLE
    }

    fun clearStatus() {
        hideStatusRow()
        if (clipView?.visibility != VISIBLE && slots.all { it.visibility == GONE }) {
            visibility = GONE
        }
    }

    fun isStatusShown(): Boolean = statusView?.visibility == VISIBLE

    private fun hideStatusRow() {
        statusView?.visibility = GONE
    }

    private fun ensureStatusView(): TextView {
        statusView?.let { return it }
        return TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(STATUS_TEXT_COLOR.toInt())
            // Smaller than suggestions so the full limit line fits on one line.
            setTextSize(TypedValue.COMPLEX_UNIT_SP, STATUS_TEXT_SP)
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            isFocusable = false
            isClickable = true
            background = androidx.core.content.ContextCompat.getDrawable(
                context,
                app.vboard.R.drawable.strip_status_background,
            )
            val hPad = dp(STATUS_HPAD_DP)
            val vPad = dp(STATUS_VPAD_DP)
            setPadding(hPad, vPad, hPad, vPad)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
            setOnTouchListener { touched, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        if (!touched.isEnabled) return@setOnTouchListener false
                        touched.isPressed = true
                        touched.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        onStatusTap?.invoke()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touched.isPressed = false
                        if (event.actionMasked == MotionEvent.ACTION_UP) touched.performClick()
                        true
                    }
                    else -> false
                }
            }
            addView(this)
            statusView = this
        }
    }

    private fun ensureClipView(): LinearLayout {
        clipView?.let { return it }
        val label = TextView(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, SUGGESTION_TEXT_SP)
            maxLines = 1
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(CLIP_ICON_GAP_DP)
            }
        }
        clipText = label
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            isClickable = true
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            addView(android.widget.ImageView(context).apply {
                setImageDrawable(app.vboard.ClipboardIconDrawable(context))
                scaleType = android.widget.ImageView.ScaleType.CENTER
                isFocusable = false
                layoutParams = LayoutParams(dp(CLIP_ICON_DP), dp(CLIP_ICON_DP))
            })
            addView(label)
            armClip(this)
        }
        addView(row)
        clipView = row
        return row
    }

    private fun armClip(view: View) {
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!touched.isEnabled) return@setOnTouchListener false
                    val full = clipFull
                    if (full.isNullOrEmpty()) return@setOnTouchListener false
                    touched.isPressed = true
                    touched.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onClipPick?.invoke(full)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touched.isPressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) touched.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun arm(slot: TextView) {
        slot.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!touched.isEnabled) return@setOnTouchListener false
                    touched.isPressed = true
                    touched.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    (touched as TextView).text.toString().takeIf { it.isNotEmpty() }?.let { onPick?.invoke(it) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touched.isPressed = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) touched.performClick()
                    true
                }
                else -> false
            }
        }
    }

    companion object {
        const val MAX_SLOTS = 3

        /** Suggestion label size; the idle-row spacer is two "M"s at this size. */
        const val SUGGESTION_TEXT_SP = 16f

        /** Mid-grey dividers that stand out on the dark bar, 2dp thick. */
        private const val DIVIDER_COLOR = 0xFF5A5E66
        private const val DIVIDER_WIDTH_DP = 2
        private const val DIVIDER_HEIGHT_DP = 14
        /** Clipboard chip icon: same glyph as the tools-row chip. */
        private const val CLIP_ICON_DP = 20
        private const val CLIP_ICON_GAP_DP = 6
        /** Status capsule: pale-red text on the dark-red pill. */
        private const val STATUS_TEXT_COLOR = 0xFFFFD7D7
        private const val STATUS_TEXT_SP = 13f
        private const val STATUS_HPAD_DP = 12
        private const val STATUS_VPAD_DP = 6
    }
}
