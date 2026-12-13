package app.riba.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.widget.LinearLayout
import kotlin.math.PI
import kotlin.math.sin

/**
 * The top of the mod's menu: the Riba fish (branding/riba_minimal.svg, drawn
 * here with no background: its body in the text colour, so it shows in light
 * and dark themes) swimming in place and bubbles rising behind it, within the
 * header only: it is the header's own layout, its texts drawn over them.
 */
class RibaHero(context: Context, private val palette: Palette, private val fishTop: Float, private val fishSize: Float) : LinearLayout(context) {
    init {
        orientation = VERTICAL
        setWillNotDraw(false)
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fish = Path().apply {
        moveTo(236f, 512f)
        cubicTo(292f, 429f, 383f, 375f, 487f, 375f)
        cubicTo(585f, 375f, 661f, 427f, 699f, 476f)
        lineTo(788f, 415f)
        quadTo(805f, 403f, 805f, 425f)
        lineTo(805f, 599f)
        quadTo(805f, 621f, 788f, 609f)
        lineTo(699f, 548f)
        cubicTo(661f, 597f, 585f, 649f, 487f, 649f)
        cubicTo(383f, 649f, 292f, 595f, 236f, 512f)
        close()
        addCircle(357f, 496f, 20f, Path.Direction.CW) // the eye, a hole
        fillType = Path.FillType.EVEN_ODD
    }
    private val drawn = Path()
    private val matrix = Matrix()
    private val start = SystemClock.uptimeMillis()

    private class Bubble(val x: Float, val size: Float, val speed: Float, val phase: Float, val color: Int)

    private val bubbles = List(16) { i ->
        val r = java.util.Random(i * 7919L)
        Bubble(
            x = r.nextFloat(),
            size = 3f + r.nextFloat() * 7f,
            speed = 0.05f + r.nextFloat() * 0.08f,
            phase = r.nextFloat(),
            color = when (i % 3) {
                0 -> palette.accent
                1 -> Palette.CYAN
                else -> Palette.PINK
            },
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val t = (SystemClock.uptimeMillis() - start) / 1000f
        val d = resources.displayMetrics.density

        val fy = fishTop + fishSize / 2
        // Bubbles, rising and swaying, fading near the top.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f * d
        for (b in bubbles) {
            val f = (t * b.speed + b.phase) % 1f
            val y = h * (1.1f - f * 1.2f)
            val x = w * b.x + sin((t + b.phase * 10) * 1.6f) * 8 * d
            val fade = (if (f < 0.15f) f / 0.15f else if (f > 0.7f) (1 - f) / 0.3f else 1f).coerceIn(0f, 1f)
            paint.color = withAlpha(b.color, (0x90 * fade).toInt())
            canvas.drawCircle(x, y, b.size * d * (0.7f + 0.3f * f), paint)
        }
        paint.style = Paint.Style.FILL

        // The fish: 1024-unit art scaled to the box, bobbing and tilting a little.
        val side = fishSize * 1.6f
        val k = side / 1024f
        val bob = sin(t * 2 * PI.toFloat() / 2.6f) * 4 * d
        val tilt = sin(t * 2 * PI.toFloat() / 2.6f + 0.8f) * 4f
        fun layer(dx: Float, dy: Float, color: Int) {
            matrix.reset()
            matrix.postTranslate(-512f + dx, -512f + dy)
            matrix.postScale(k, k)
            matrix.postRotate(tilt)
            matrix.postTranslate(w / 2 - 8 * k, fy + bob)
            fish.transform(matrix, drawn)
            paint.color = color
            canvas.drawPath(drawn, paint)
        }
        layer(-12f, -9f, Palette.CYAN)
        layer(12f, 9f, Palette.PINK)
        layer(0f, 0f, palette.text)

        if (isAttachedToWindow && isShown) postInvalidateOnAnimation()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        invalidate()
    }

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
}
