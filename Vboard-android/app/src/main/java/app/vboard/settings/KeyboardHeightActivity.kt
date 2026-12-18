package app.vboard.settings

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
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
 * and Home -> Settings. The full-width mockup sits docked at the bottom edge
 * like the real keyboard; dragging its top strip up grows it and down shrinks
 * it. Saves ONLY on release (ACTION_UP) or Save. Back exits without saving an
 * in-progress drag; a released drag is already saved. Numbers only, no text.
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
                Gravity.BOTTOM,
            )
            setOnTouchListener { v, event -> handleDrag(v, event) }
        }
        container.addView(previewView)
        container.post {
            previewView.maxFrameHeightPx = container.height
            renderPreview()
        }

        val root = findViewById<View>(R.id.height_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            previewView.bottomInsetPx = bars.bottom
            insets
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
                    previewView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
     * Full-width bottom-docked Canvas preview of the 5-row keyboard with a
     * drag handle strip along its top edge. Draws blank keycaps only (no text).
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

        var bottomInsetPx: Int = 0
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
            color = ContextCompat.getColor(context, R.color.keyboard_surface)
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
        private val framePath = Path()
        private val keyRect = RectF()
        private val handleRect = RectF()

        fun setActiveDrag(dragging: Boolean) {
            if (activeDrag != dragging) {
                activeDrag = dragging
                invalidate()
            }
        }

        private fun desiredHeightPx(): Int {
            val content = ((rowHeightDp * ROW_COUNT + ROW_GAP_DP * (ROW_COUNT - 1) +
                FRAME_TOP_DP + FRAME_BOTTOM_DP) * density).toInt()
            val raw = content + bottomInsetPx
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
            val r = 16f * density
            val radii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            framePath.reset()
            frameRect.set(0f, 0f, width.toFloat(), height.toFloat())
            framePath.addRoundRect(frameRect, radii, Path.Direction.CW)
            canvas.drawPath(framePath, framePaint)

            val stroke = if (activeDrag) activeBorderPaint else borderPaint
            val half = stroke.strokeWidth / 2f
            framePath.reset()
            frameRect.set(half, half, width - half, height + stroke.strokeWidth)
            framePath.addRoundRect(frameRect, radii, Path.Direction.CW)
            canvas.drawPath(framePath, stroke)

            val topStrip = FRAME_TOP_DP * density
            val handleW = 48f * density
            val handleH = 4f * density
            val handleLeft = (width - handleW) / 2f
            val handleTop = (topStrip - handleH) / 2f
            handleRect.set(handleLeft, handleTop, handleLeft + handleW, handleTop + handleH)
            canvas.drawRoundRect(handleRect, handleH / 2f, handleH / 2f, handlePaint)

            val padX = FRAME_SIDE_DP * density
            val bottomPad = FRAME_BOTTOM_DP * density + bottomInsetPx
            val gap = ROW_GAP_DP * density
            val available = (height - topStrip - bottomPad - gap * (ROW_COUNT - 1)).coerceAtLeast(1f)
            val rowH = available / ROW_COUNT
            val keyGap = KEY_GAP_DP * density
            val keyRadius = 6f * density
            val innerW = (width - padX * 2f).coerceAtLeast(1f)

            for (rowIndex in 0 until ROW_COUNT) {
                val y = topStrip + rowIndex * (rowH + gap)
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
        }

        private companion object {
            const val ROW_COUNT = 5
            const val FRAME_TOP_DP = 24f
            const val FRAME_SIDE_DP = 6f
            const val FRAME_BOTTOM_DP = 8f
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
