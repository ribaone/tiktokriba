package app.riba.feature.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How the mod draws a loading indicator, the same in TikTok, in the previews
 * and on the start screen: Material 3's shapes that turn into one another,
 * three dots, or a picture that moves.
 */
object LoaderArt {
    enum class Style(val key: String) { TIKTOK("tiktok"), SHAPES("shapes"), DOTS("dots"), IMAGE("image") }

    enum class Motion(val key: String) { SPIN("spin"), PULSE("pulse"), BOUNCE("bounce"), SWING("swing"), FLIP("flip"), BLINK("blink"), STILL("still") }

    /**
     * [size]: part of the box the indicator takes, 0.4..1. [speed]: 0.5 slow,
     * 1 normal, 2 fast. [second]: the other colour (TikTok's two balls, dots).
     */
    class Look(
        val style: Style,
        val color: Int,
        val second: Int,
        val image: Bitmap? = null,
        val motion: Motion = Motion.SPIN,
        val size: Float = 1f,
        val speed: Float = 1f,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val rect = RectF()

    /**
     * Draws [look] in a square [box] px wide around ([cx], [cy]) at [t] ms;
     * [pull] 0..1 while a list is being pulled down, null while loading.
     * Main thread (shared paint and path).
     */
    fun draw(canvas: Canvas, cx: Float, cy: Float, box: Float, t: Long, pull: Float?, look: Look) {
        val time = (t * look.speed).toLong()
        when (look.style) {
            Style.SHAPES -> shapes(canvas, cx, cy, box * 0.5f * look.size, time, pull, look.color)
            Style.DOTS -> dots(canvas, cx, cy, box * look.size, time, pull, look.color, look.second)
            Style.IMAGE -> image(canvas, cx, cy, box * look.size, time, pull, look)
            Style.TIKTOK -> balls(canvas, cx, cy, box * look.size, time, pull, look.color, look.second)
        }
    }

    // --- Material 3 shapes -------------------------------------------------

    private const val SAMPLES = 96
    private const val MORPH_MS = 650L
    private const val TURN_MS = 4500L

    /** Radius at each sample angle, the largest being 1. */
    private val SHAPES: List<FloatArray> = listOf<(Double) -> Double>(
        { a -> 1 + 0.12 * cos(10 * a) }, // soft burst
        { a -> 1 + 0.085 * cos(9 * a) }, // cookie
        { a -> 1 + 0.15 * cos(5 * a) }, // pentagon
        { a -> ellipse(a, 0.62) }, // pill
        { a -> 1 + 0.06 * cos(8 * a) }, // sunny
        { a -> 1 + 0.14 * cos(4 * a) }, // four-leaf cookie
        { a -> ellipse(a, 0.82) }, // oval
    ).map { f ->
        val r = FloatArray(SAMPLES) { f(2 * PI * it / SAMPLES).toFloat() }
        val top = r.max()
        FloatArray(SAMPLES) { r[it] / top }
    }

    private fun ellipse(a: Double, b: Double) = b / sqrt((b * cos(a)) * (b * cos(a)) + sin(a) * sin(a))

    /** Ease out with a little overshoot, as a spring settles. */
    private fun spring(f: Float): Float {
        val c = 1.7f
        val x = f - 1
        return 1 + (c + 1) * x * x * x + c * x * x
    }

    private fun shapes(canvas: Canvas, cx: Float, cy: Float, radius: Float, t: Long, pull: Float?, color: Int) {
        val n = SHAPES.size
        val from: FloatArray
        val to: FloatArray
        val e: Float
        val turn: Float
        val scale: Float
        if (pull != null) {
            from = SHAPES[0]; to = SHAPES[0]; e = 0f
            turn = pull * 270f
            scale = pull.coerceIn(0f, 1f)
        } else {
            val step = t / MORPH_MS
            from = SHAPES[(step % n).toInt()]
            to = SHAPES[((step + 1) % n).toInt()]
            e = spring((t % MORPH_MS) / MORPH_MS.toFloat())
            turn = (t % TURN_MS) * 360f / TURN_MS + (step % 4 + e) * 90f
            scale = 1f
        }
        if (scale <= 0.01f) return
        val r = radius * 0.86f * scale
        path.reset()
        val angle0 = turn * PI.toFloat() / 180f
        fun point(k: Int): Pair<Float, Float> {
            val i = k % SAMPLES
            val rr = r * (from[i] + (to[i] - from[i]) * e)
            val a = angle0 + 2 * PI.toFloat() * i / SAMPLES
            return (cx + rr * cos(a)) to (cy + rr * sin(a))
        }
        // Through the midpoints, each sample a control point: smooth all round.
        val (x0, y0) = point(0)
        val (x1, y1) = point(1)
        path.moveTo((x0 + x1) / 2, (y0 + y1) / 2)
        for (k in 1..SAMPLES) {
            val (px, py) = point(k)
            val (nx, ny) = point(k + 1)
            path.quadTo(px, py, (px + nx) / 2, (py + ny) / 2)
        }
        path.close()
        paint.color = color
        paint.alpha = 255
        canvas.drawPath(path, paint)
    }

    // --- Dots --------------------------------------------------------------

    private const val DOTS_MS = 1100L

    private fun dots(canvas: Canvas, cx: Float, cy: Float, box: Float, t: Long, pull: Float?, color: Int, second: Int) {
        val r = box * 0.11f
        val gap = r * 2.9f
        for (k in 0 until 3) {
            val x = cx + (k - 1) * gap
            val scale: Float
            val lift: Float
            if (pull != null) {
                scale = (pull * 3 - k).coerceIn(0f, 1f)
                lift = 0f
            } else {
                val phase = ((t + (3 - k) * DOTS_MS / 6) % DOTS_MS) / DOTS_MS.toFloat()
                val wave = max(0f, sin(phase * 2 * PI.toFloat()))
                scale = 0.6f + 0.4f * wave
                lift = wave * r * 1.2f
            }
            if (scale <= 0.01f) continue
            paint.color = if (k == 1) second else color
            paint.alpha = (255 * (0.55f + 0.45f * scale)).toInt()
            canvas.drawCircle(x, cy - lift, r * scale, paint)
        }
        paint.alpha = 255
    }

    // --- TikTok's two balls (only in previews; in TikTok its own view draws them) ---

    private const val BALLS_MS = 800L

    private fun balls(canvas: Canvas, cx: Float, cy: Float, box: Float, t: Long, pull: Float?, color: Int, second: Int) {
        val r = box * 0.16f
        val f = pull ?: ((t % BALLS_MS) / BALLS_MS.toFloat())
        val swap = pull == null && (t / BALLS_MS) % 2 == 1L
        val eased = if (f < 0.5f) 2 * f * f else 2 * f * (2 - f) - 1
        val span = box * 0.5f - r * 1.2f
        val x1 = cx - span + 2 * span * eased
        val x2 = cx + span - 2 * span * eased
        val grow = if (eased < 0.5f) eased * 2 else 2 - eased * 2
        paint.color = if (swap) second else color
        canvas.drawCircle(x1, cy, r * (1 + 0.25f * grow), paint)
        paint.color = if (swap) color else second
        canvas.drawCircle(x2, cy, r * (1 - 0.375f * grow), paint)
    }

    // --- A picture ---------------------------------------------------------

    private fun image(canvas: Canvas, cx: Float, cy: Float, side: Float, t: Long, pull: Float?, look: Look) {
        val bitmap = look.image
        val s = t / 1000f
        var turn = 0f
        var scaleX = 1f
        var scaleY = 1f
        var dy = 0f
        var alpha = 1f
        if (pull != null) {
            turn = pull * 360f
            scaleX = pull.coerceIn(0f, 1f); scaleY = scaleX
        } else when (look.motion) {
            Motion.SPIN -> turn = (s * 360f) % 360f
            Motion.PULSE -> { scaleX = 0.82f + 0.18f * (0.5f + 0.5f * sin(s * 2 * PI.toFloat() * 1.2f)); scaleY = scaleX }
            Motion.BOUNCE -> dy = -abs(sin(s * PI.toFloat() * 1.6f)) * side * 0.18f
            Motion.SWING -> turn = 22f * sin(s * 2 * PI.toFloat() * 0.9f)
            Motion.FLIP -> scaleX = cos(s * PI.toFloat() * 1.2f)
            Motion.BLINK -> alpha = 0.35f + 0.65f * (0.5f + 0.5f * cos(s * 2 * PI.toFloat()))
            Motion.STILL -> {}
        }
        if (scaleY <= 0.01f) return
        canvas.save()
        canvas.translate(cx, cy + dy)
        canvas.rotate(turn)
        canvas.scale(scaleX, scaleY)
        paint.alpha = (255 * alpha).toInt()
        if (bitmap != null) {
            val k = min(side / bitmap.width, side / bitmap.height)
            val w = bitmap.width * k
            val h = bitmap.height * k
            rect.set(-w / 2, -h / 2, w / 2, h / 2)
            canvas.drawBitmap(bitmap, null, rect, paint)
        } else {
            // No picture yet: a ring with a gap shows where it will be.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = side * 0.08f
            paint.color = look.color
            paint.alpha = (255 * alpha).toInt()
            rect.set(-side * 0.4f, -side * 0.4f, side * 0.4f, side * 0.4f)
            canvas.drawArc(rect, 0f, 280f, false, paint)
            paint.style = Paint.Style.FILL
        }
        paint.alpha = 255
        canvas.restore()
    }
}
