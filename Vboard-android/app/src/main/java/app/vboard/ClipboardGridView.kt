package app.vboard

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager

/**
 * Full-area clipboard panel: replaces the whole keyboard (the host hides the
 * top bar and key rows while this is visible). Header + RECENT label on top,
 * cards in a 2-column staggered grid below, scrolling inside the panel.
 * Previews truncate via [ClipboardPreview]; the full text passes on tap.
 * Holds no data; the service pushes snapshots via [setItems].
 */
class ClipboardGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    var onPick: ((String) -> Unit)? = null
    var onDelete: ((Int) -> Unit)? = null
    var onClear: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null

    private val adapter = CardAdapter()
    private val list: RecyclerView
    private val emptyHint: TextView

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF17181B.toInt())
        visibility = GONE
        isFocusable = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        val side = dp(12)
        setPadding(side, dp(8), side, 0)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        header.addView(TextView(context).apply {
            contentDescription = "Back to keyboard"
            setText("‹")
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 24f
            gravity = Gravity.CENTER
            isFocusable = false
            isClickable = true
            background = ContextCompat.getDrawable(context, R.drawable.topbar_button_background)
            layoutParams = LayoutParams(dp(36), dp(36))
            arm(this) { onBack?.invoke() }
        })
        header.addView(TextView(context).apply {
            setText("Clipboard")
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 20f
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
            }
        })
        header.addView(TextView(context).apply {
            contentDescription = "Clear clipboard history"
            setText("Clear all")
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            isFocusable = false
            isClickable = true
            setPadding(dp(8), dp(4), dp(8), dp(4))
            arm(this) { onClear?.invoke() }
        })
        addView(header)

        addView(TextView(context).apply {
            setText("RECENT")
            setTextColor(0xFF9AA0A6.toInt())
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
        })

        emptyHint = TextView(context).apply {
            setText("Copied text will appear here")
            setTextColor(0xFF9AA0A6.toInt())
            textSize = 14f
            gravity = Gravity.CENTER
            isFocusable = false
            visibility = GONE
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(24)
            }
        }

        list = RecyclerView(context).apply {
            layoutManager = StaggeredGridLayoutManager(GRID_COLUMNS, StaggeredGridLayoutManager.VERTICAL)
            adapter = this@ClipboardGridView.adapter
            isFocusable = false
            isVerticalScrollBarEnabled = true
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
            // 4dp card margins on every side make the required 8dp gaps.
            addItemDecoration(GapDecoration(dp(CARD_GAP_DP)))
        }
        addView(list)
        addView(emptyHint)
    }

    /** Rebuilds cards newest-first; [items] is already capped by the store. */
    fun setItems(items: List<String>) {
        adapter.items = items
        adapter.notifyDataSetChanged()
        val empty = items.isEmpty()
        list.visibility = if (empty) GONE else VISIBLE
        emptyHint.visibility = if (empty) VISIBLE else GONE
    }

    private inner class CardAdapter : RecyclerView.Adapter<CardHolder>() {
        var items: List<String> = emptyList()

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CardHolder {
            val card = LinearLayout(context).apply {
                orientation = VERTICAL
                isFocusable = false
                isClickable = true
                background = ContextCompat.getDrawable(context, R.drawable.clipboard_card_background)
                setPadding(dp(CARD_PAD_DP), dp(8), dp(CARD_PAD_DP), dp(CARD_PAD_DP))
                layoutParams = StaggeredGridLayoutManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
            }
            val x = TextView(context).apply {
                contentDescription = "Delete this copy"
                setText("✕")
                setTextColor(0xFF9AA0A6.toInt())
                textSize = 14f
                gravity = Gravity.CENTER
                isFocusable = false
                isClickable = true
                layoutParams = LayoutParams(dp(32), dp(32)).apply {
                    gravity = Gravity.END
                }
            }
            val preview = TextView(context).apply {
                // Preview only; the full text passes through on tap.
                // Never logged anywhere by convention.
                setTextColor(0xFFFFFFFF.toInt())
                textSize = 14f
                maxLines = CARD_MAX_LINES
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.TOP
                isFocusable = false
            }
            card.addView(x)
            card.addView(preview)
            return CardHolder(card, preview, x)
        }

        override fun onBindViewHolder(holder: CardHolder, position: Int) {
            val text = items[position]
            holder.preview.text = ClipboardPreview.card(text)
            // Tap (not finger-down) so scrolling the grid never pastes.
            holder.card.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                onPick?.invoke(text)
            }
            holder.x.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                val index = holder.adapterPosition
                if (index != RecyclerView.NO_POSITION) onDelete?.invoke(index)
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private class CardHolder(
        val card: LinearLayout,
        val preview: TextView,
        val x: TextView,
    ) : RecyclerView.ViewHolder(card)

    /** Equal gaps around every card; adjacent margins add up to 8dp. */
    private class GapDecoration(private val gapPx: Int) : RecyclerView.ItemDecoration() {
        override fun getItemOffsets(
            outRect: android.graphics.Rect,
            view: View,
            parent: RecyclerView,
            state: RecyclerView.State,
        ) {
            outRect.set(gapPx, gapPx, gapPx, gapPx)
        }
    }

    private fun arm(view: android.view.View, onDown: () -> Unit) {
        view.setOnTouchListener { touched, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (!touched.isEnabled) return@setOnTouchListener false
                    touched.isPressed = true
                    touched.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onDown()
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

    companion object {
        private const val GRID_COLUMNS = 2
        private const val CARD_MAX_LINES = 4
        private const val CARD_PAD_DP = 12
        private const val CARD_GAP_DP = 4
    }
}
