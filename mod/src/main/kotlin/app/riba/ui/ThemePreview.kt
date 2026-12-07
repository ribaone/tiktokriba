package app.riba.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import app.riba.feature.theme.ThemeEngine

/**
 * A small screen drawn in a theme's colours and shapes: a top bar, a card
 * with text and a button, a bottom bar. Material 3 has pill buttons, round
 * cards and a pill behind the chosen tab; TikTok has its square-ish ones.
 */
class ThemePreview(context: Context) : View(context) {
    var look: ThemeEngine.Look? = null
        set(value) {
            field = value
            invalidate()
        }

    /** Outline when chosen. */
    var chosen = false
        set(value) {
            field = value
            invalidate()
        }
    var outline = 0

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val d = resources.displayMetrics.density

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val w = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(w, (w * 1.35f).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val l = look ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        val m = l.material
        val outer = if (m) 16 * d else 10 * d
        paint.style = Paint.Style.FILL

        // The screen.
        rect.set(0f, 0f, w, h)
        paint.color = l.page
        canvas.drawRoundRect(rect, outer, outer, paint)

        val pad = w * 0.08f
        // Title.
        paint.color = l.text
        rect.set(pad, pad, pad + w * 0.45f, pad + 9 * d)
        canvas.drawRoundRect(rect, 4.5f * d, 4.5f * d, paint)

        // A card: avatar, two lines, a button.
        val cardTop = pad + 22 * d
        val cardBottom = cardTop + h * 0.42f
        paint.color = l.card
        rect.set(pad, cardTop, w - pad, cardBottom)
        val cardRadius = if (m) 14 * d else 6 * d
        canvas.drawRoundRect(rect, cardRadius, cardRadius, paint)
        val inner = pad + 10 * d
        paint.color = l.accent2
        canvas.drawCircle(inner + 11 * d, cardTop + 21 * d, 11 * d, paint)
        paint.color = l.text
        rect.set(inner + 28 * d, cardTop + 13 * d, w - pad - 14 * d, cardTop + 20 * d)
        canvas.drawRoundRect(rect, 3.5f * d, 3.5f * d, paint)
        paint.color = l.text2
        rect.set(inner + 28 * d, cardTop + 25 * d, w - pad - 34 * d, cardTop + 30 * d)
        canvas.drawRoundRect(rect, 2.5f * d, 2.5f * d, paint)
        // The button: full pill in Material, TikTok's 4dp corners otherwise.
        val bTop = cardBottom - 40 * d
        rect.set(inner, bTop, w - pad - 10 * d, bTop + 28 * d)
        paint.color = l.accent
        val bRadius = if (m) 14 * d else 3 * d
        canvas.drawRoundRect(rect, bRadius, bRadius, paint)
        paint.color = l.onAccent
        val labelW = rect.width() * 0.4f
        rect.set(rect.centerX() - labelW / 2, rect.centerY() - 2.5f * d, rect.centerX() + labelW / 2, rect.centerY() + 2.5f * d)
        canvas.drawRoundRect(rect, 2.5f * d, 2.5f * d, paint)

        // A link line under the card.
        paint.color = l.accent
        rect.set(pad, cardBottom + 12 * d, pad + w * 0.35f, cardBottom + 18 * d)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
        paint.color = l.text2
        rect.set(pad + w * 0.38f, cardBottom + 12 * d, w - pad, cardBottom + 18 * d)
        canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)

        // The bottom bar: five tabs, the first chosen.
        val barTop = h - 38 * d
        paint.color = l.nav
        rect.set(0f, barTop, w, h)
        canvas.save()
        canvas.clipRect(rect)
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, outer, outer, paint)
        canvas.restore()
        val step = w / 5
        for (i in 0 until 5) {
            val cx = step * i + step / 2
            val cy = barTop + 17 * d
            if (i == 0 && m) {
                paint.color = l.navIndicator
                rect.set(cx - 14 * d, cy - 8 * d, cx + 14 * d, cy + 8 * d)
                canvas.drawRoundRect(rect, 8 * d, 8 * d, paint)
            }
            paint.color = if (i == 0) l.text else l.text2
            if (i == 2 && !m) {
                paint.color = l.accent
                rect.set(cx - 10 * d, cy - 7 * d, cx + 10 * d, cy + 7 * d)
                canvas.drawRoundRect(rect, 3 * d, 3 * d, paint)
            } else {
                canvas.drawCircle(cx, cy, 4.5f * d, paint)
            }
        }

        if (chosen) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * d
            paint.color = outline
            rect.set(1.5f * d, 1.5f * d, w - 1.5f * d, h - 1.5f * d)
            canvas.drawRoundRect(rect, outer, outer, paint)
        }
    }
}
