package app.vboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.vboard.BackArrowDrawable
import app.vboard.R

/**
 * Standalone drag-to-size keyboard height picker. Opened from Setup step 5
 * and Home -> Settings. Dragging resizes the mini preview live and saves ONLY
 * on release (ACTION_UP). Back exits without saving an in-progress drag; a
 * released drag is already saved immediately. Numbers only, no typed text.
 */
class KeyboardHeightActivity : AppCompatActivity() {

    private lateinit var store: SettingsStore
    private lateinit var valueView: TextView
    private lateinit var previewView: HeightPreviewView
    private var previewDp: Int = BoardHeight.DEFAULT_DP

    private var dragStartRawY = 0f
    private var dragStartDp = BoardHeight.DEFAULT_DP
    private var dragging = false

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_keyboard_height)
        store = SettingsStore(this)
        previewDp = BoardHeight.clamp(
            savedInstanceState?.getInt(KEY_PREVIEW_DP, store.getKeyboardHeightDp())
                ?: store.getKeyboardHeightDp(),
        )

        val root = findViewById<View>(R.id.height_root)
        val baseBottom = root.paddingBottom
        val baseLeft = root.paddingLeft
        val baseTop = root.paddingTop
        val baseRight = root.paddingRight
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(baseLeft, baseTop, baseRight, baseBottom + bars.bottom)
            insets
        }

        findViewById<ImageView>(R.id.btn_back).apply {
            setImageDrawable(BackArrowDrawable(this@KeyboardHeightActivity))
            setOnClickListener { finish() }
        }

        valueView = findViewById(R.id.tv_height_value)
        val container = findViewById<FrameLayout>(R.id.preview_container)
        previewView = HeightPreviewView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            )
            setOnTouchListener { v, event -> handleDrag(v, event) }
        }
        container.addView(previewView)
        container.post {
            previewView.maxFrameHeightPx = container.height
            renderPreview()
        }

        findViewById<TextView>(R.id.btn_reset_height).setOnClickListener {
            previewDp = BoardHeight.DEFAULT_DP
            renderPreview()
        }

        findViewById<Button>(R.id.btn_save_height).apply {
            background = saveBackground()
            backgroundTintList = null
            setTextColor(color(android.R.color.black))
            setOnClickListener {
                store.setKeyboardHeightDp(previewDp)
                finish()
            }
        }

        renderPreview()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_PREVIEW_DP, previewDp)
    }

    private fun handleDrag(view: View, event: MotionEvent): Boolean {
        val density = resources.displayMetrics.density
        return when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartRawY = event.rawY
                dragStartDp = previewDp
                dragging = true
                previewView.setActiveDrag(true)
                view.parent?.requestDisallowInterceptTouchEvent(true)
                true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val next = BoardHeight.fromDrag(dragStartDp, event.rawY - dragStartRawY, density)
                if (next != previewDp) {
                    previewDp = next
                    renderPreview()
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) return false
                previewDp = BoardHeight.fromDrag(dragStartDp, event.rawY - dragStartRawY, density)
                dragging = false
                previewView.setActiveDrag(false)
                renderPreview()
                store.setKeyboardHeightDp(previewDp)
                true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (!dragging) return false
                dragging = false
                previewDp = dragStartDp
                previewView.setActiveDrag(false)
                renderPreview()
                true
            }
            else -> false
        }
    }

    private fun renderPreview() {
        val label = BoardHeight.summary(previewDp)
        valueView.text = label
        previewView.rowHeightDp = previewDp
        previewView.contentDescription = "Keyboard height preview, $label"
    }

    private fun saveBackground(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(14).toFloat()
        setColor(color(R.color.setup_ivory))
    }

    private fun color(id: Int): Int = ContextCompat.getColor(this, id)

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    /**
     * Minimal Canvas preview of the 5-row keyboard inside a grey rounded frame
     * with a bottom drag handle. Draws blank keycaps only (no text).
     */
    private class HeightPreviewView(context: Context) : View(context) {
        var rowHeightDp: Int = BoardHeight.DEFAULT_DP
            set(value) {
                val clamped = BoardHeight.clamp(value)
                if (field != clamped) {
                    field = clamped
                    requestLayout()
                    invalidate()
                }
            }

        var maxFrameHeightPx: Int = 0
            set(value) {
                if (field != value) {
                    field = value
                    requestLayout()
                    invalidate()
                }
            }

        private var activeDrag = false

        private val density = context.resources.displayMetrics.density
        private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.setup_card)
            style = Paint.Style.FILL
        }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.setup_border)
            style = Paint.Style.STROKE
            strokeWidth = 1f * density
        }
        private val activeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.setup_ivory_60)
            style = Paint.Style.STROKE
            strokeWidth = 1.5f * density
        }
        private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.keycap)
            style = Paint.Style.FILL
        }
        private val modKeyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.keycap_modifier)
            style = Paint.Style.FILL
        }
        private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ContextCompat.getColor(context, R.color.setup_ivory_60)
            style = Paint.Style.FILL
        }
        private val frameRect = RectF()
        private val keyRect = RectF()
        private val handleRect = RectF()

        fun setActiveDrag(dragging: Boolean) {
            if (activeDrag != dragging) {
                activeDrag = dragging
                invalidate()
            }
        }

        private fun desiredHeightPx(): Int {
            val raw = ((rowHeightDp * ROW_COUNT + ROW_GAP_DP * (ROW_COUNT - 1) + FRAME_TOP_DP + FRAME_BOTTOM_DP) * density).toInt()
            return if (maxFrameHeightPx > 0) raw.coerceAtMost(maxFrameHeightPx) else raw
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val desired = desiredHeightPx()
            val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.AT_MOST) {
                desired.coerceAtMost(MeasureSpec.getSize(heightMeasureSpec))
            } else {
                desired
            }
            setMeasuredDimension(width, height)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val halfStroke = borderPaint.strokeWidth / 2f
            frameRect.set(halfStroke, halfStroke, width - halfStroke, height - halfStroke)
            val frameRadius = 16f * density
            canvas.drawRoundRect(frameRect, frameRadius, frameRadius, framePaint)
            canvas.drawRoundRect(
                frameRect,
                frameRadius,
                frameRadius,
                if (activeDrag) activeBorderPaint else borderPaint,
            )

            val padX = FRAME_SIDE_DP * density
            val top = FRAME_TOP_DP * density
            val bottomReserve = FRAME_BOTTOM_DP * density
            val gap = ROW_GAP_DP * density
            val available = (height - top - bottomReserve - gap * (ROW_COUNT - 1)).coerceAtLeast(1f)
            val rowH = available / ROW_COUNT
            val keyGap = KEY_GAP_DP * density
            val keyRadius = 6f * density
            val innerW = (width - padX * 2f).coerceAtLeast(1f)

            for (rowIndex in 0 until ROW_COUNT) {
                val y = top + rowIndex * (rowH + gap)
                val spec = ROW_WEIGHTS[rowIndex]
                val totalWeight = spec.sumOf { it.first.toDouble() }.toFloat()
                val usableW = (innerW - keyGap * (spec.size - 1)).coerceAtLeast(1f)
                var x = padX
                for ((weight, isModifier) in spec) {
                    val keyW = usableW * (weight / totalWeight)
                    keyRect.set(x, y, x + keyW, y + rowH)
                    canvas.drawRoundRect(
                        keyRect,
                        keyRadius,
                        keyRadius,
                        if (isModifier) modKeyPaint else keyPaint,
                    )
                    x += keyW + keyGap
                }
            }

            // Bottom drag handle pill
            val handleW = 44f * density
            val handleH = 4f * density
            val handleLeft = (width - handleW) / 2f
            val handleTop = height - (bottomReserve + handleH) / 2f
            handleRect.set(handleLeft, handleTop, handleLeft + handleW, handleTop + handleH)
            canvas.drawRoundRect(handleRect, handleH / 2f, handleH / 2f, handlePaint)
        }

        private companion object {
            const val ROW_COUNT = 5
            const val FRAME_TOP_DP = 10f
            const val FRAME_SIDE_DP = 8f
            const val FRAME_BOTTOM_DP = 22f
            const val ROW_GAP_DP = 4f
            const val KEY_GAP_DP = 4f

            val ROW_WEIGHTS: List<List<Pair<Float, Boolean>>> = listOf(
                List(10) { 1f to false },
                List(10) { 1f to false },
                List(9) { 1f to false },
                listOf(1.5f to true) + List(7) { 1f to false } + listOf(1.5f to true),
                listOf(
                    1.2f to true,
                    0.9f to false,
                    0.9f to false,
                    4.2f to true,
                    0.9f to false,
                    1.6f to true,
                ),
            )
        }
    }

    companion object {
        private const val KEY_PREVIEW_DP = "preview_dp"
    }
}
