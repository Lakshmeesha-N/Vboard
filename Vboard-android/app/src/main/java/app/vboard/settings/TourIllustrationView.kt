package app.vboard.settings

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import app.vboard.R
import kotlin.math.abs
import kotlin.math.sin

/**
 * Static illustration for one tour card (no Android audio/network, no user
 * text — every string drawn here is a fixed demo string). The view draws a
 * phone-outline frame plus a simple per-card scene: full keyboard with a
 * ringed mic, check pill, cleanup before/after, or floating pills.
 * [cardIndex] follows [TourCards] order; changing it redraws.
 */
class TourIllustrationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    var cardIndex: Int = 0
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val ivory = ContextCompat.getColor(context, R.color.setup_ivory)
    private val ivoryDim = ContextCompat.getColor(context, R.color.setup_ivory_60)
    private val border = ContextCompat.getColor(context, R.color.setup_border)
    private val card = ContextCompat.getColor(context, R.color.setup_card)
    private val bg = ContextCompat.getColor(context, R.color.setup_bg)
    private val keycap = ContextCompat.getColor(context, R.color.keycap)

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private fun dp(value: Float): Float = value * density

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        // Card 1 is full-bleed (no frame, per image copy 4); cards 2-4 draw
        // their own cut-off frame inside their painters.
        when (cardIndex) {
            0 -> drawMicCard(canvas, w, h)
            1 -> drawCheckCard(canvas, w, h)
            2 -> drawCleanupCard(canvas, w, h)
            else -> drawSmallModeCard(canvas, w, h)
        }
    }

    // Card 1: full-bleed chunky keyboard (no frame, per image copy 4).
    // Bright labels, white-ringed mic, leftward enter arrow. Rows size
    // themselves to the view so the board stays big on any screen.
    private fun drawMicCard(canvas: Canvas, w: Float, h: Float) {
        val contentL = dp(8f)
        val contentR = w - dp(8f)
        val contentW = contentR - contentL
        val gap = dp(6f)
        val keyW = (contentW - 9 * gap) / 10f
        val barH = dp(40f)
        // Board ends near the view bottom so the title sits right under it.
        val keyH = ((h * 0.55f - barH - 5 * gap) / 5f).coerceAtMost(dp(48f))
        var top = (h * 0.92f - (barH + 5 * (keyH + gap))).coerceAtLeast(dp(8f))

        // Top bar: grid chip left; ringed mic + one plain circle right.
        val cy = top + barH / 2f
        val iconR = dp(16f)
        fill.color = card
        canvas.drawCircle(contentL + iconR, cy, iconR, fill)
        fill.color = ivory
        val gx = contentL + iconR
        val s = dp(4.5f)
        canvas.drawRect(gx - s - dp(1f), cy - s - dp(1f), gx - dp(1f), cy - dp(1f), fill)
        canvas.drawRect(gx + dp(1f), cy - s - dp(1f), gx + s + dp(1f), cy - dp(1f), fill)
        canvas.drawRect(gx - s - dp(1f), cy + dp(1f), gx - dp(1f), cy + s + dp(1f), fill)
        canvas.drawRect(gx + dp(1f), cy + dp(1f), gx + s + dp(1f), cy + s + dp(1f), fill)
        fill.color = card
        canvas.drawCircle(contentR - iconR, cy, iconR, fill)
        val micCx = contentR - iconR - iconR * 2f - dp(8f)
        line.color = ivory
        canvas.drawCircle(micCx, cy, iconR, line)
        drawBars(canvas, micCx, cy, ivory)
        top += barH + gap

        // Rows 1-2: full 10-key rows with labels.
        top = drawLabelRow(canvas, "1234567890", contentL, top, keyW, keyH, gap, 8f, 255)
        top = drawLabelRow(canvas, "qwertyuiop", contentL, top, keyW, keyH, gap, 8f, 255)
        // Row 3: 9 keys, centered.
        val row3W = 9 * keyW + 8 * gap
        top = drawLabelRow(canvas, "asdfghjkl", contentL + (contentW - row3W) / 2f, top, keyW, keyH, gap, 8f, 255)
        // Row 4: shift + 7 letters + backspace.
        var x = contentL
        val wide = keyW * 1.5f
        drawKey(canvas, x, top, wide, keyH, glyph = GLYPH_SHIFT, radiusDp = 8f, labelAlpha = 255)
        x += wide + gap
        for (ch in "zxcvbnm") {
            drawKey(canvas, x, top, keyW, keyH, label = ch.toString(), radiusDp = 8f, labelAlpha = 255)
            x += keyW + gap
        }
        drawKey(canvas, x, top, contentR - x, keyH, glyph = GLYPH_BACKSPACE, radiusDp = 8f, labelAlpha = 255)
        top += keyH + gap
        // Row 5: ?123 + comma + wide space + period + enter.
        x = contentL
        drawKey(canvas, x, top, wide, keyH, label = "?123", small = true, radiusDp = 8f, labelAlpha = 255)
        x += wide + gap
        drawKey(canvas, x, top, keyW, keyH, label = ",", radiusDp = 8f, labelAlpha = 255)
        x += keyW + gap
        val enterW = wide
        drawKey(canvas, x, top, contentR - x - keyW - gap - enterW - gap, keyH, label = null, radiusDp = 8f, labelAlpha = 255)
        x = contentR - keyW - gap - enterW
        drawKey(canvas, x, top, keyW, keyH, label = ".", radiusDp = 8f, labelAlpha = 255)
        x += keyW + gap
        drawKey(canvas, x, top, enterW, keyH, glyph = GLYPH_ENTER, radiusDp = 8f, labelAlpha = 255)
    }

    private fun drawLabelRow(
        canvas: Canvas,
        labels: String,
        startX: Float,
        top: Float,
        keyW: Float,
        keyH: Float,
        gap: Float,
        radiusDp: Float = 5f,
        labelAlpha: Int = 190,
    ): Float {
        var x = startX
        for (ch in labels) {
            drawKey(canvas, x, top, keyW, keyH, label = ch.toString(), radiusDp = radiusDp, labelAlpha = labelAlpha)
            x += keyW + gap
        }
        return top + keyH + gap
    }

    private fun drawKey(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        label: String? = null,
        small: Boolean = false,
        glyph: Int = GLYPH_NONE,
        radiusDp: Float = 5f,
        labelAlpha: Int = 190,
    ) {
        if (width <= 0 || height <= 0) return
        fill.color = keycap
        canvas.drawRoundRect(RectF(left, top, left + width, top + height), dp(radiusDp), dp(radiusDp), fill)
        val cx = left + width / 2f
        val midY = top + height / 2f
        // Glyphs scale with key height so they stay proportional on big boards.
        val g = (height / dp(30f)).coerceAtLeast(0.8f)
        when (glyph) {
            GLYPH_SHIFT -> {
                line.color = ivory
                val gs = g * 0.7f
                canvas.drawLine(cx - dp(6f) * gs, midY + dp(2f) * gs, cx, midY - dp(5f) * gs, line)
                canvas.drawLine(cx, midY - dp(5f) * gs, cx + dp(6f) * gs, midY + dp(2f) * gs, line)
                canvas.drawLine(cx, midY - dp(5f) * gs, cx, midY + dp(6f) * gs, line)
            }
            GLYPH_BACKSPACE -> {
                line.color = ivory
                val gs = g * 0.7f
                canvas.drawRoundRect(
                    RectF(cx - dp(8f) * gs, midY - dp(6f) * gs, cx + dp(8f) * gs, midY + dp(6f) * gs),
                    dp(2f), dp(2f), line,
                )
                canvas.drawLine(cx - dp(3f) * gs, midY - dp(3f) * gs, cx + dp(3f) * gs, midY + dp(3f) * gs, line)
                canvas.drawLine(cx + dp(3f) * gs, midY - dp(3f) * gs, cx - dp(3f) * gs, midY + dp(3f) * gs, line)
            }
            GLYPH_ENTER -> {
                line.color = ivory
                val gs = g * 0.7f
                canvas.drawLine(cx + dp(8f) * gs, midY, cx - dp(6f) * gs, midY, line)
                canvas.drawLine(cx - dp(6f) * gs, midY, cx + dp(2f) * gs, midY - dp(6f) * gs, line)
                canvas.drawLine(cx - dp(6f) * gs, midY, cx + dp(2f) * gs, midY + dp(6f) * gs, line)
            }
        }
        if (label != null) {
            text.color = ivory
            text.alpha = labelAlpha
            text.textSize = (height * if (small) 0.24f else 0.30f).coerceAtLeast(dp(if (small) 9f else 11f))
            canvas.drawText(label, cx, midY + text.textSize * 0.35f, text)
            text.alpha = 255
        }
    }

    // Card 2: wide recording pill (timer + dotted wave + X + white check)
    // with a dim preview box below, inside the cut-off frame.
    private fun drawCheckCard(canvas: Canvas, w: Float, h: Float) {
        // Bottom half of the phone, ending early to leave air above the title.
        val left = dp(24f)
        val right = w - dp(24f)
        val cutY = h * 0.40f
        val bottom = h * 0.82f
        val radius = dp(24f)
        stroke.color = border
        val shell = Path()
        shell.moveTo(left, cutY)
        shell.lineTo(left, bottom - radius)
        shell.quadTo(left, bottom, left + radius, bottom)
        shell.lineTo(right - radius, bottom)
        shell.quadTo(right, bottom, right, bottom - radius)
        shell.lineTo(right, cutY)
        canvas.drawPath(shell, stroke)
        val frame = RectF(left, cutY, right, bottom)
        // Recording pill sits ~30dp below the cut.
        val cy = cutY + dp(30f) + dp(20f)
        val pillL = frame.left + dp(10f)
        val pillR = frame.right - dp(10f)
        fill.color = card
        canvas.drawRoundRect(RectF(pillL, cy - dp(20f), pillR, cy + dp(20f)), dp(20f), dp(20f), fill)
        stroke.color = border
        canvas.drawRoundRect(RectF(pillL, cy - dp(20f), pillR, cy + dp(20f)), dp(20f), dp(20f), stroke)
        text.textAlign = Paint.Align.LEFT
        text.color = ivoryDim
        text.textSize = dp(10f)
        canvas.drawText("0:05", pillL + dp(8f), cy + dp(3.5f), text)
        // Wave: a few tall lead bars, then uniform dots.
        fill.color = ivory
        var x = pillL + dp(46f)
        val waveEnd = pillR - dp(66f)
        var i = 0
        while (x < waveEnd) {
            val r = if (i < 5) {
                dp(1.4f) + dp(2.4f) * sin(i * 1.2f).coerceAtLeast(0.15f)
            } else {
                dp(1.4f)
            }
            canvas.drawCircle(x, cy, r, fill)
            x += dp(5f)
            i++
        }
        // X, then the white check circle at the right end.
        line.color = ivoryDim
        val xx = pillR - dp(48f)
        canvas.drawLine(xx, cy - dp(6f), xx + dp(10f), cy + dp(6f), line)
        canvas.drawLine(xx + dp(10f), cy - dp(6f), xx, cy + dp(6f), line)
        fill.color = ivory
        canvas.drawCircle(pillR - dp(18f), cy, dp(12f), fill)
        line.color = bg
        canvas.drawLine(pillR - dp(24f), cy, pillR - dp(20f), cy + dp(5f), line)
        canvas.drawLine(pillR - dp(20f), cy + dp(5f), pillR - dp(12f), cy - dp(5f), line)
        text.textAlign = Paint.Align.CENTER
        // Dim preview box below the pill, half height for air above the title.
        val boxW = (frame.right - frame.left) * 0.72f
        val boxL = (w - boxW) / 2f
        fill.color = card
        canvas.drawRoundRect(
            RectF(boxL, cy + dp(36f), boxL + boxW, cy + dp(36f) + dp(60f)),
            dp(12f), dp(12f), fill,
        )
    }

    // Card 3: two dim reference lines above a mini keyboard whose far-right
    // ring button is highlighted. Strings match the mockup verbatim.
    private fun drawCleanupCard(canvas: Canvas, w: Float, h: Float) {
        // Bottom half of the phone, ending early to leave air above the title.
        val left = dp(24f)
        val right = w - dp(24f)
        val cutY = h * 0.40f
        val bottom = h * 0.82f
        val radius = dp(24f)
        stroke.color = border
        val shell = Path()
        shell.moveTo(left, cutY)
        shell.lineTo(left, bottom - radius)
        shell.quadTo(left, bottom, left + radius, bottom)
        shell.lineTo(right - radius, bottom)
        shell.quadTo(right, bottom, right, bottom - radius)
        shell.lineTo(right, cutY)
        canvas.drawPath(shell, stroke)
        val frame = RectF(left, cutY, right, bottom)
        val railL = frame.left + dp(10f)
        val railR = frame.right - dp(10f)
        text.textAlign = Paint.Align.LEFT
        text.color = ivoryDim
        text.textSize = dp(11f)
        canvas.drawText("Reed-to refer to text", w * 0.30f, h * 0.50f, text)
        text.textSize = dp(12f)
        canvas.drawText("→  Read to polish your text", w * 0.30f, h * 0.56f, text)
        text.textAlign = Paint.Align.CENTER
        // Mini keyboard: grid chip left, two dim rows, ring kept at right.
        val gap = dp(4f)
        val chipCx = railL + dp(8f) + dp(14f)
        val ringCx = railR - dp(8f) - dp(14f)
        val keyTop = h * 0.62f
        val keyH = dp(24f)
        val keysL = chipCx + dp(14f) + gap
        val keysR = ringCx - dp(14f) - gap
        val keyW = (keysR - keysL - 9 * gap) / 10f
        if (keyW > 0) {
            var top = keyTop
            for (row in listOf("1234567890", "qwertyuiop")) {
                var x = keysL
                for (ch in row) {
                    drawKey(canvas, x, top, keyW, keyH, label = ch.toString())
                    x += keyW + gap
                }
                top += keyH + gap
            }
        }
        val midY = keyTop + keyH / 2f
        fill.color = card
        canvas.drawCircle(chipCx, midY, dp(14f), fill)
        fill.color = ivory
        val s = dp(4f)
        canvas.drawRect(chipCx - s - dp(1f), midY - s - dp(1f), chipCx - dp(1f), midY - dp(1f), fill)
        canvas.drawRect(chipCx + dp(1f), midY - s - dp(1f), chipCx + s + dp(1f), midY - dp(1f), fill)
        canvas.drawRect(chipCx - s - dp(1f), midY + dp(1f), chipCx - dp(1f), midY + s + dp(1f), fill)
        canvas.drawRect(chipCx + dp(1f), midY + dp(1f), chipCx + s + dp(1f), midY + s + dp(1f), fill)
        line.color = ivory
        canvas.drawCircle(ringCx, midY, dp(14f), line)
    }

    // Card 4: bottom half of the phone (cut at top like cards 2-3) holding
    // the hor_ver pills — vertical mic/X/keyboard at right, horizontal
    // mic/X/keyboard/flip below it — plus the side drag arrow.
    private fun drawSmallModeCard(canvas: Canvas, w: Float, h: Float) {
        val left = dp(24f)
        val right = w - dp(24f)
        val cutY = h * 0.40f
        val bottom = h * 0.82f
        val radius = dp(24f)
        stroke.color = border
        val shell = Path()
        shell.moveTo(left, cutY)
        shell.lineTo(left, bottom - radius)
        shell.quadTo(left, bottom, left + radius, bottom)
        shell.lineTo(right - radius, bottom)
        shell.quadTo(right, bottom, right, bottom - radius)
        shell.lineTo(right, cutY)
        canvas.drawPath(shell, stroke)
        val cx = w / 2f
        // Vertical pill hugging the right frame edge, below the cut.
        val vW = dp(40f)
        val vH = dp(120f)
        val vLeft = right - dp(10f) - vW
        val vTop = cutY + dp(24f)
        pillWithGlyphs(canvas, vLeft, vTop, vW, vH, vertical = true)
        // Horizontal pill, lower left inside the frame — wide so the
        // mic, keyboard and X sit clear with space between them.
        val hW = dp(150f)
        val hH = dp(40f)
        val hLeft = cx - dp(75f)
        val hTop = (vTop + vH + dp(20f)).coerceAtMost(bottom - dp(10f) - hH)
        pillWithGlyphs(canvas, hLeft, hTop, hW, hH, vertical = false)
        line.color = ivoryDim
        // Curved arrow left of the vertical pill, head pointing down.
        val side = Path()
        val sx = vLeft - dp(10f)
        side.moveTo(sx, vTop + dp(18f))
        side.quadTo(sx - dp(28f), vTop + vH / 2f, sx, vTop + vH - dp(18f))
        canvas.drawPath(side, line)
        drawArrowHead(canvas, sx, vTop + vH - dp(18f), 0.35f, 1f)
    }

    private fun drawArrowHead(canvas: Canvas, x: Float, y: Float, dx: Float, dy: Float) {
        val len = kotlin.math.hypot(dx, dy).coerceAtLeast(0.001f)
        val ux = dx / len
        val uy = dy / len
        val s = dp(7f)
        val px = -uy
        val py = ux
        line.color = ivoryDim
        canvas.drawLine(x, y, x - s * ux + s * 0.45f * px, y - s * uy + s * 0.45f * py, line)
        canvas.drawLine(x, y, x - s * ux - s * 0.45f * px, y - s * uy - s * 0.45f * py, line)
    }

    private fun pillWithGlyphs(
        canvas: Canvas,
        left: Float,
        top: Float,
        pillW: Float,
        pillH: Float,
        vertical: Boolean,
    ) {
        fill.color = card
        canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), dp(20f), dp(20f), fill)
        stroke.color = border
        canvas.drawRoundRect(RectF(left, top, left + pillW, top + pillH), dp(20f), dp(20f), stroke)
        line.color = ivory
        val lw = line.strokeWidth
        line.strokeWidth = dp(3f)
        if (vertical) {
            // Vertical pill: mic, keyboard, X top to bottom.
            val gx = left + pillW / 2f
            drawPillMic(canvas, gx, top + pillH * 1f / 4f)
            drawPillKeyboard(canvas, gx, top + pillH * 2f / 4f)
            drawPillX(canvas, gx, top + pillH * 3f / 4f)
        } else {
            // Horizontal pill: mic, keyboard, X left to right.
            val gy = top + pillH / 2f
            drawPillMic(canvas, left + pillW * 1f / 4f, gy)
            drawPillKeyboard(canvas, left + pillW * 2f / 4f, gy)
            drawPillX(canvas, left + pillW * 3f / 4f, gy)
        }
        line.strokeWidth = lw
    }

    private fun drawPillMic(canvas: Canvas, gx: Float, gy: Float) {
        // Filled capsule head.
        fill.color = ivory
        canvas.drawRoundRect(RectF(gx - dp(4.5f), gy - dp(9f), gx + dp(4.5f), gy + dp(3f)), dp(4.5f), dp(4.5f), fill)
        // U-stand + stem.
        canvas.drawLine(gx - dp(8f), gy - dp(2f), gx - dp(8f), gy + dp(4f), line)
        canvas.drawLine(gx + dp(8f), gy - dp(2f), gx + dp(8f), gy + dp(4f), line)
        canvas.drawArc(RectF(gx - dp(8f), gy - dp(4f), gx + dp(8f), gy + dp(12f)), 0f, 180f, false, line)
        canvas.drawLine(gx, gy + dp(12f), gx, gy + dp(16f), line)
    }

    private fun drawPillKeyboard(canvas: Canvas, gx: Float, gy: Float) {
        canvas.drawRoundRect(RectF(gx - dp(10f), gy - dp(7f), gx + dp(10f), gy + dp(7f)), dp(3f), dp(3f), line)
        fill.color = ivory
        for (row in 0 until 2) {
            for (col in 0 until 3) {
                canvas.drawCircle(gx - dp(5f) + col * dp(5f), gy - dp(2.5f) + row * dp(5f), dp(1.6f), fill)
            }
        }
    }

    private fun drawPillX(canvas: Canvas, gx: Float, gy: Float) {
        canvas.drawLine(gx - dp(7f), gy - dp(7f), gx + dp(7f), gy + dp(7f), line)
        canvas.drawLine(gx + dp(7f), gy - dp(7f), gx - dp(7f), gy + dp(7f), line)
    }

    private fun drawBars(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        line.color = color
        val savedWidth = line.strokeWidth
        line.strokeWidth = dp(1.6f)
        for (k in -2..2) {
            val half = dp(3f) + dp(1.5f) * (2 - abs(k))
            canvas.drawLine(cx + k * dp(3f), cy - half, cx + k * dp(3f), cy + half, line)
        }
        line.strokeWidth = savedWidth
    }

    companion object {
        private const val GLYPH_NONE = 0
        private const val GLYPH_SHIFT = 1
        private const val GLYPH_BACKSPACE = 2
        private const val GLYPH_ENTER = 3
    }
}
