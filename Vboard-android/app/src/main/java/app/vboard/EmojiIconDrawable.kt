package app.vboard

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable
import kotlin.math.roundToInt

/**
 * Thin outline smiley: circle, two dot eyes, curved smile. 2dp stroke in
 * the same white as the other key labels; no emoji-font glyph, so it never
 * renders as a yellow emoji. Emoji key icon.
 */
class EmojiIconDrawable(context: Context) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val boxPx = 20f * density
    private val arc = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        val radius = boxPx / 2 - stroke.strokeWidth
        canvas.drawCircle(cx, cy, radius, stroke)
        val eyeR = 1.3f * density
        val eyeDx = 3f * density
        val eyeDy = 2f * density
        canvas.drawCircle(cx - eyeDx, cy - eyeDy, eyeR, fill)
        canvas.drawCircle(cx + eyeDx, cy - eyeDy, eyeR, fill)
        val smileRx = 5f * density
        val smileRy = 4f * density
        val smileCy = cy + 1f * density
        arc.set(cx - smileRx, smileCy - smileRy, cx + smileRx, smileCy + smileRy)
        canvas.drawArc(arc, 20f, 140f, false, stroke)
    }

    override fun getIntrinsicWidth(): Int = boxPx.roundToInt()

    override fun getIntrinsicHeight(): Int = boxPx.roundToInt()

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        fill.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        fill.colorFilter = colorFilter
    }

    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
