package app.vboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat

/**
 * Ivory progress ring on a dark track (Home "Words spoken" card).
 * Pure draw calls; [fraction] is clamped 0..1 and redraws on set.
 */
class UsageRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var fraction: Float = 0f
        set(value) {
            field = value.coerceIn(0f, 1f)
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f * density
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.setup_border)
    }
    private val progress = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 14f * density
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.setup_ivory)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = 14f * density / 2f + 2f * density
        val left = pad
        val top = pad
        val right = width - pad
        val bottom = height - pad
        if (right <= left || bottom <= top) return
        canvas.drawArc(left, top, right, bottom, 0f, 360f, false, track)
        if (fraction > 0f) {
            canvas.drawArc(left, top, right, bottom, -90f, 360f * fraction, false, progress)
        }
    }
}
