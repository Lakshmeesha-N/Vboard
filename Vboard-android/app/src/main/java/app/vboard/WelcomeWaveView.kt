package app.vboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import kotlin.math.PI
import kotlin.math.sin

/**
 * Static thin violet wave line for the Welcome screen. Pure draw calls,
 * no animation, no dependencies.
 */
class WelcomeWaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // One thin violet wave line, nothing else.
        val cy = h * 0.50f
        val twoDp = 2f * resources.displayMetrics.density
        wave(canvas, w, cy, h * 0.18f, phase = 0.0, color = "#6C4BFF", width = twoDp)
    }

    private fun yAt(x: Float, w: Float, cy: Float, amp: Float, phase: Double): Float =
        (cy + amp * sin((x / w) * PI * 3.0 + phase)).toFloat()

    private fun wave(
        canvas: Canvas,
        w: Float,
        cy: Float,
        amp: Float,
        phase: Double,
        color: String,
        width: Float,
    ) {
        paint.color = Color.parseColor(color)
        paint.strokeWidth = width
        val path = Path()
        path.moveTo(0f, yAt(0f, w, cy, amp, phase))
        var x = 0f
        while (x <= w) {
            x += 4f
            path.lineTo(x, yAt(x, w, cy, amp, phase))
        }
        canvas.drawPath(path, paint)
    }
}
