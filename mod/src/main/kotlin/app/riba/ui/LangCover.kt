package app.riba.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import android.view.animation.LinearInterpolator
import app.riba.feature.lang.Change

/**
 * A language's cover: one of its own changes as a poster, the old text struck
 * through and the new one as large as fits. With [animated] the old text stands
 * there first, gets crossed out and gives way; then comes the next change.
 */
class LangCover(context: Context, colour: Int, samples: List<Change>, name: String, private val animated: Boolean = false) : View(context) {
    /** [paper] under it, [ink] for everything on it. */
    class Colour(val paper: Int, val ink: Int)

    private val unit = resources.displayMetrics.density
    private val changes = samples.ifEmpty { listOf(Change("", name)) }
    private val ink = of(colour).ink
    private var index = 0
    /** 0: the old text stands large; 1: the new one does. */
    private var turn = 1f
    private var animator: ValueAnimator? = null
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = face(context); isFakeBoldText = true; color = ink }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL); color = ink }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }

    /** How [text] goes on the cover: its lines and their size. */
    private class Fit(val lines: List<String>, val size: Float)

    private fun fit(text: String, width: Float, height: Float): Fit {
        big.textSize = 100f
        val words = text.trim().split(Regex("\\s+"))
        // In one line or a word a line, whichever comes out larger.
        val best = listOf(listOf(text.trim()), words).distinct().map { lines ->
            Fit(lines, minOf(width / lines.maxOf(big::measureText) * 100f, height / (lines.size * LEADING + TAIL)))
        }.maxByOrNull { it.size }!!
        return Fit(best.lines, minOf(best.size, 76 * unit))
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        val change = changes[index % changes.size]
        val oldSize = minOf(h * 0.13f, 17 * unit).coerceAtLeast(12 * unit)
        val top = if (change.from.isEmpty()) 0f else oldSize * 1.5f
        val new = fit(change.to, w, h - top)
        if (change.from.isEmpty() || turn >= 1f) {
            if (change.from.isNotEmpty()) old(canvas, change.from, oldSize, w)
            return words(canvas, new, top, 255)
        }
        // 0..0.25 the old text stands, ..0.6 the line goes over it, ..1 it shrinks to its place and the new one comes up.
        val strike = ((turn - 0.25f) / 0.35f).coerceIn(0f, 1f)
        val swap = ((turn - 0.6f) / 0.4f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) }
        val was = fit(change.from, w, h - top)
        // One after the other: two large words over each other are unreadable.
        val come = ((swap - 0.5f) * 2).coerceIn(0f, 1f)
        if (come > 0f) {
            old(canvas, change.from, oldSize, w, (come * 255).toInt())
            words(canvas, new, top + (1 - come) * h * 0.2f, (come * 255).toInt())
        }
        val left = ((1 - swap * 2).coerceAtLeast(0f) * 255).toInt()
        if (left > 0) {
            val y = top * (1 - swap)
            words(canvas, was, y, left)
            line.alpha = left
            was.lines.forEachIndexed { i, text ->
                val part = (strike * was.lines.size - i).coerceIn(0f, 1f)
                val middle = y + was.size * (LEADING * i + 0.54f)
                if (part > 0f) canvas.drawRect(0f, middle - was.size * 0.05f, big.measureText(text) * part, middle + was.size * 0.05f, line)
            }
        }
    }

    private fun words(canvas: Canvas, fit: Fit, top: Float, alpha: Int) {
        big.textSize = fit.size
        big.alpha = alpha
        fit.lines.forEachIndexed { i, text -> canvas.drawText(text, -fit.size * 0.04f, top + fit.size * (LEADING * i + 0.84f), big) }
    }

    private fun old(canvas: Canvas, text: String, size: Float, width: Float, alpha: Int = 255) {
        small.textSize = size
        small.alpha = alpha * 3 / 4
        val shown = text.substring(0, small.breakText(text, true, width, null))
        canvas.drawText(shown, 0f, size, small)
        line.alpha = alpha * 3 / 4
        canvas.drawRect(0f, size * 0.62f, small.measureText(shown), size * 0.62f + maxOf(1.5f * unit, size * 0.09f), line)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!animated || changes[0].from.isEmpty() || (Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled())) return
        turn = 0f
        animator = ValueAnimator.ofFloat(0f, CYCLE_MS.toFloat()).apply {
            duration = CYCLE_MS
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = (it.animatedValue as Float / TURN_MS).coerceAtMost(1f)
                if (now != turn) {
                    turn = now
                    invalidate()
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationRepeat(animation: Animator) {
                    index++
                }
            })
            start()
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    private class Paper(color: Int, private val radius: Float) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

        override fun draw(canvas: Canvas) =
            canvas.drawRoundRect(bounds.left.toFloat(), bounds.top.toFloat(), bounds.right.toFloat(), bounds.bottom.toFloat(), radius, radius, paint)

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
        }

        override fun setColorFilter(filter: ColorFilter?) {
            paint.colorFilter = filter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    companion object {
        private const val LEADING = 0.94f
        /** Room under the last line for what hangs below it. */
        private const val TAIL = 0.15f
        private const val CYCLE_MS = 3800L
        private const val TURN_MS = 1500f

        /** A cover is known by its number here, also on the server: only add at the end. */
        val COLOURS = listOf(
            Colour(0xFFE0103F.toInt(), 0xFFFFFFFF.toInt()),
            Colour(0xFF1A2370.toInt(), 0xFFF7DB55.toInt()),
            Colour(0xFFB8F2D0.toInt(), 0xFF063D24.toInt()),
            Colour(0xFFFFCF33.toInt(), 0xFF3A1500.toInt()),
            Colour(0xFF4B1FA8.toInt(), 0xFFEBDDFF.toInt()),
            Colour(0xFF10231B.toInt(), 0xFF7DF5B0.toInt()),
            Colour(0xFFFF6B2C.toInt(), 0xFF2A0C00.toInt()),
            Colour(0xFFF1E9DA.toInt(), 0xFFB81D2B.toInt()),
        )

        /** TikTok's boldest type, or the font the user chose instead of it. */
        private fun face(context: Context): Typeface = Tux.text(context, Tux.Font.LARGE, native = true).typeface ?: Typeface.DEFAULT_BOLD

        /** The cover's background. Drawn here: the mod's themes recolour TikTok's pink in ordinary backgrounds. */
        fun paper(number: Int, radius: Int): Drawable = Paper(of(number).paper, radius.toFloat())

        fun of(number: Int) = COLOURS[Math.floorMod(number, COLOURS.size)]
    }
}
