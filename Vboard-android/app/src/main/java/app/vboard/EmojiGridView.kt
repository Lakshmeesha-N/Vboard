package app.vboard

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView

/**
 * Full-area emoji panel, Gboard-style: one vertically scrollable list with
 * full-span section headers (Recent + 9 categories). The bottom tabs jump
 * to a section; scrolling the list auto-highlights the visible tab. Holds
 * no data; the service pushes snapshots via [setSections].
 *
 * Cells use click listeners (never consume DOWN) so the list always scrolls.
 * Emoji glyphs get their color from the system emoji font; this view sets no
 * color on them, only the app's default grays on chrome text.
 */
class EmojiGridView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    data class EmojiSection(val name: String, val emojis: List<String>)

    var onPick: ((String) -> Unit)? = null
    var onBack: (() -> Unit)? = null
    var onBackspace: (() -> Unit)? = null

    /** Tab tapped by the user; the service scrolls via setSections. */
    var onTab: ((Int) -> Unit)? = null

    /** List scrolled into a new section; service tracks it, no UI loop. */
    var onSectionVisible: ((Int) -> Unit)? = null

    private val adapter = EmojiAdapter { emoji -> onPick?.invoke(emoji) }
    private val grid: RecyclerView
    private val tabBox: LinearLayout
    private var tabNames: List<String> = emptyList()
    private var selectedTab = 0

    init {
        orientation = VERTICAL
        setBackgroundColor(0xFF17181B.toInt())
        visibility = GONE
        isFocusable = false
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)

        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        header.addView(TextView(context).apply {
            contentDescription = "Back to keyboard"
            text = "‹ ABC"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 18f
            gravity = Gravity.CENTER
            isFocusable = false
            isClickable = true
            background = ContextCompat.getDrawable(context, R.drawable.topbar_button_background)
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, dp(36)).apply {
                setPadding(dp(8), 0, dp(8), 0)
            }
            arm(this) { onBack?.invoke() }
        })
        header.addView(TextView(context).apply {
            text = "Emoji"
            setTextColor(0xFF9AA0A6.toInt())
            textSize = 13f
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(8)
            }
        })
        header.addView(TextView(context).apply {
            contentDescription = "Delete"
            text = "⌫"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 22f
            gravity = Gravity.CENTER
            isFocusable = false
            isClickable = true
            background = ContextCompat.getDrawable(context, R.drawable.topbar_button_background)
            layoutParams = LayoutParams(dp(48), dp(36))
            arm(this) { onBackspace?.invoke() }
        })
        addView(header)

        val manager = GridLayoutManager(context, GRID_COLUMNS)
        manager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int =
                if (adapter.isFullSpan(position)) GRID_COLUMNS else 1
        }
        grid = RecyclerView(context).apply {
            isFocusable = false
            layoutManager = manager
            adapter = this@EmojiGridView.adapter
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f)
        }
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(view: RecyclerView, dx: Int, dy: Int) {
                val first = manager.findFirstVisibleItemPosition()
                if (first == RecyclerView.NO_POSITION) return
                val section = adapter.sectionForPosition(first)
                if (section != selectedTab && section in tabNames.indices) {
                    selectedTab = section
                    renderTabs()
                    onSectionVisible?.invoke(section)
                }
            }
        })
        addView(grid)

        tabBox = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
        val tabScroll = HorizontalScrollView(context).apply {
            isFocusable = false
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(4)
            }
            addView(tabBox)
        }
        addView(tabScroll)
    }

    /**
     * Replaces all sections and jumps to [scrollTo]. Tab taps and picks
     * rebuild through here; the list keeps one continuous scroll position
     * per section header.
     */
    fun setSections(sections: List<EmojiSection>, scrollTo: Int) {
        tabNames = sections.map { it.name }
        selectedTab = scrollTo.coerceIn(0, (tabNames.size - 1).coerceAtLeast(0))
        renderTabs()
        adapter.submit(sections)
        grid.scrollToPosition(adapter.headerPosition(selectedTab))
    }

    /** Highlight-only tab change, used after tap-driven jumps. */
    fun setSelectedTab(index: Int) {
        if (index !in tabNames.indices || index == selectedTab) return
        selectedTab = index
        renderTabs()
    }

    private fun renderTabs() {
        tabBox.removeAllViews()
        tabNames.forEachIndexed { index, name ->
            tabBox.addView(tab(index, name))
        }
    }

    private fun tab(index: Int, name: String): TextView {
        val selected = index == selectedTab
        return TextView(context).apply {
            text = name
            setTextColor(if (selected) 0xFFFFFFFF.toInt() else 0xFF9AA0A6.toInt())
            textSize = 13f
            gravity = Gravity.CENTER
            isFocusable = false
            isClickable = true
            background = if (selected) {
                ContextCompat.getDrawable(context, R.drawable.tools_chip_background)
            } else {
                null
            }
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
            ).apply {
                if (index > 0) marginStart = dp(4)
            }
            contentDescription = "$name emoji"
            arm(this) { onTab?.invoke(index) }
        }
    }

    private fun arm(view: View, onDown: () -> Unit) {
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

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private class EmojiAdapter(
        private val onCell: (String) -> Unit,
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val items = mutableListOf<Item>()
        private val headerPositions = mutableListOf<Int>()

        private data class Item(val type: Int, val text: String)

        fun submit(sections: List<EmojiSection>) {
            items.clear()
            headerPositions.clear()
            sections.forEach { section ->
                headerPositions.add(items.size)
                items.add(Item(TYPE_HEADER, section.name))
                if (section.emojis.isEmpty()) {
                    items.add(Item(TYPE_HINT, HINT_EMPTY))
                } else {
                    section.emojis.forEach { emoji -> items.add(Item(TYPE_CELL, emoji)) }
                }
            }
            notifyDataSetChanged()
        }

        fun isFullSpan(position: Int): Boolean {
            if (position !in items.indices) return true
            return items[position].type != TYPE_CELL
        }

        fun headerPosition(section: Int): Int =
            headerPositions.getOrElse(section) { 0 }

        fun sectionForPosition(position: Int): Int {
            var section = 0
            headerPositions.forEachIndexed { index, headerPos ->
                if (headerPos <= position) section = index
            }
            return section
        }

        override fun getItemViewType(position: Int): Int = items[position].type

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val density = parent.resources.displayMetrics.density
            return if (viewType == TYPE_CELL) {
                val pad = (4 * density).toInt()
                Cell(
                    TextView(parent.context).apply {
                        gravity = Gravity.CENTER
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, CELL_SP)
                        isFocusable = false
                        isClickable = true
                        setPadding(pad, pad, pad, pad)
                        layoutParams = RecyclerView.LayoutParams(
                            RecyclerView.LayoutParams.MATCH_PARENT,
                            RecyclerView.LayoutParams.WRAP_CONTENT,
                        )
                    },
                    onCell,
                )
            } else {
                val label = TextView(parent.context).apply {
                    // Section header or empty-section hint: app default gray.
                    setTextColor(0xFF9AA0A6.toInt())
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = false
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT,
                    )
                }
                if (viewType == TYPE_HEADER) {
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, HEADER_SP)
                    label.setPadding(
                        (12 * density).toInt(), (8 * density).toInt(),
                        (12 * density).toInt(), (4 * density).toInt(),
                    )
                } else {
                    label.setTextSize(TypedValue.COMPLEX_UNIT_SP, HINT_SP)
                    label.gravity = Gravity.CENTER
                    label.setPadding(0, (16 * density).toInt(), 0, (16 * density).toInt())
                }
                Hint(label)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            when (holder) {
                is Cell -> holder.bind(item.text)
                is Hint -> holder.bind(item.text)
            }
        }

        override fun getItemCount(): Int = items.size

        /**
         * Click listener, never consumes DOWN: the RecyclerView keeps
         * intercepting drags, so the grid always scrolls like Gboard.
         */
        private class Cell(
            private val label: TextView,
            private val onCell: (String) -> Unit,
        ) : RecyclerView.ViewHolder(label) {

            private var emoji: String = ""

            init {
                label.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onCell(emoji)
                }
            }

            fun bind(value: String) {
                emoji = value
                label.text = value
                label.contentDescription = "Insert $value"
            }
        }

        private class Hint(
            private val label: TextView,
        ) : RecyclerView.ViewHolder(label) {

            fun bind(value: String) {
                label.text = value
            }
        }
    }

    companion object {
        private const val GRID_COLUMNS = 8
        private const val CELL_SP = 28f
        private const val HEADER_SP = 13f
        private const val HINT_SP = 14f
        private const val TYPE_HEADER = 0
        private const val TYPE_CELL = 1
        private const val TYPE_HINT = 2
        private const val HINT_EMPTY = "Nothing here yet"
    }
}
