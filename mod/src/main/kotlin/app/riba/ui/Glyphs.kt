package app.riba.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * The few line icons the mod's screen needs, drawn as strokes on a 24×24 grid,
 * so the mod carries no image resources for them.
 */
class Glyph(private val color: Int, stroke: Float = 1.75f, fill: Boolean = false, private val draw: Path.() -> Unit) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = if (fill) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = stroke
    }
    private val path = Path().apply(draw)

    override fun draw(canvas: Canvas) {
        val b = bounds
        val scale = minOf(b.width(), b.height()) / 24f
        paint.color = color
        canvas.save()
        canvas.translate(b.left + (b.width() - 24f * scale) / 2, b.top + (b.height() - 24f * scale) / 2)
        canvas.scale(scale, scale)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        fun back(color: Int) = Glyph(color, 2f) {
            moveTo(15f, 5f); lineTo(8f, 12f); lineTo(15f, 19f)
        }

        fun globe(color: Int) = Glyph(color) {
            addCircle(12f, 12f, 8.5f, Path.Direction.CW)
            addOval(8.5f, 3.5f, 15.5f, 20.5f, Path.Direction.CW)
            moveTo(3.5f, 12f); lineTo(20.5f, 12f)
        }

        fun shield(color: Int) = Glyph(color) {
            moveTo(12f, 3.5f); lineTo(19f, 6f); lineTo(19f, 11.5f)
            cubicTo(19f, 15.8f, 16f, 19f, 12f, 20.5f)
            cubicTo(8f, 19f, 5f, 15.8f, 5f, 11.5f)
            lineTo(5f, 6f); close()
            moveTo(9f, 12f); lineTo(11.2f, 14.2f); lineTo(15.2f, 10f)
        }

        fun bolt(color: Int) = Glyph(color) {
            moveTo(13f, 3.5f); lineTo(6f, 13.5f); lineTo(11.5f, 13.5f)
            lineTo(11f, 20.5f); lineTo(18f, 10.5f); lineTo(12.5f, 10.5f); close()
        }

        fun document(color: Int) = Glyph(color) {
            moveTo(14f, 3.5f); lineTo(6.5f, 3.5f); lineTo(6.5f, 20.5f); lineTo(17.5f, 20.5f); lineTo(17.5f, 7f); close()
            moveTo(9.5f, 12f); lineTo(14.5f, 12f)
            moveTo(9.5f, 15.5f); lineTo(14.5f, 15.5f)
        }

        fun send(color: Int) = Glyph(color, 2.2f) {
            moveTo(12f, 19f); lineTo(12f, 5f)
            moveTo(6f, 11f); lineTo(12f, 5f); lineTo(18f, 11f)
        }

        fun heart(color: Int, fill: Boolean = false) = Glyph(color, fill = fill) {
            moveTo(12f, 19.5f)
            cubicTo(5f, 15f, 3.5f, 11.5f, 4.5f, 8.5f)
            cubicTo(5.5f, 5.5f, 9.5f, 4.5f, 12f, 7.8f)
            cubicTo(14.5f, 4.5f, 18.5f, 5.5f, 19.5f, 8.5f)
            cubicTo(20.5f, 11.5f, 19f, 15f, 12f, 19.5f)
            close()
        }

        fun restart(color: Int) = Glyph(color) {
            moveTo(19f, 12f)
            cubicTo(19f, 15.9f, 15.9f, 19f, 12f, 19f)
            cubicTo(8.1f, 19f, 5f, 15.9f, 5f, 12f)
            cubicTo(5f, 8.1f, 8.1f, 5f, 12f, 5f)
            cubicTo(14.2f, 5f, 16.1f, 6f, 17.4f, 7.5f)
            moveTo(17.5f, 3.5f); lineTo(17.5f, 7.6f); lineTo(13.4f, 7.6f)
        }

        fun download(color: Int, stroke: Float = 1.75f) = Glyph(color, stroke) {
            moveTo(12f, 4f); lineTo(12f, 15f)
            moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
            moveTo(5f, 19.5f); lineTo(19f, 19.5f)
        }

        fun note(color: Int) = Glyph(color) {
            moveTo(9.5f, 17.5f); lineTo(9.5f, 5.5f); lineTo(19f, 3.8f); lineTo(19f, 15.5f)
            addCircle(7.2f, 17.5f, 2.3f, Path.Direction.CW)
            addCircle(16.7f, 15.5f, 2.3f, Path.Direction.CW)
        }

        fun noAds(color: Int) = Glyph(color) {
            addCircle(12f, 12f, 8.5f, Path.Direction.CW)
            moveTo(6f, 6f); lineTo(18f, 18f)
        }

        fun seek(color: Int) = Glyph(color) {
            moveTo(3.5f, 15f); lineTo(20.5f, 15f)
            addCircle(10f, 15f, 2.5f, Path.Direction.CW)
            moveTo(6f, 8.5f); lineTo(9f, 6f); lineTo(6f, 3.5f)
        }

        fun warning(color: Int) = Glyph(color) {
            moveTo(12f, 4f); lineTo(21f, 19.5f); lineTo(3f, 19.5f); close()
            moveTo(12f, 10f); lineTo(12f, 14f)
            moveTo(12f, 16.8f); lineTo(12f, 16.9f)
        }

        fun link(color: Int) = Glyph(color) {
            moveTo(10f, 14f); lineTo(14f, 10f)
            moveTo(11f, 7.5f); lineTo(13.2f, 5.3f)
            cubicTo(14.9f, 3.6f, 17.6f, 3.6f, 19.2f, 5.3f)
            cubicTo(20.9f, 6.9f, 20.9f, 9.6f, 19.2f, 11.3f); lineTo(16.5f, 13f)
            moveTo(13f, 16.5f); lineTo(10.8f, 18.7f)
            cubicTo(9.1f, 20.4f, 6.4f, 20.4f, 4.8f, 18.7f)
            cubicTo(3.1f, 17.1f, 3.1f, 14.4f, 4.8f, 12.7f); lineTo(7.5f, 11f)
        }

        fun browser(color: Int) = Glyph(color) {
            addRoundRect(3.5f, 5f, 20.5f, 19f, 2.5f, 2.5f, Path.Direction.CW)
            moveTo(3.5f, 9f); lineTo(20.5f, 9f)
            moveTo(6.5f, 7f); lineTo(6.6f, 7f)
            moveTo(9f, 7f); lineTo(9.1f, 7f)
        }

        fun filter(color: Int) = Glyph(color) {
            moveTo(4f, 6f); lineTo(20f, 6f)
            moveTo(7f, 12f); lineTo(17f, 12f)
            moveTo(10f, 18f); lineTo(14f, 18f)
        }

        fun close(color: Int) = Glyph(color) {
            moveTo(7f, 7f); lineTo(17f, 17f)
            moveTo(17f, 7f); lineTo(7f, 17f)
        }

        fun chevron(color: Int) = Glyph(color) {
            moveTo(10f, 7f); lineTo(15f, 12f); lineTo(10f, 17f)
        }

        /** A ticket with notched sides and a torn line: promo codes. */
        fun ticket(color: Int) = Glyph(color) {
            moveTo(4f, 6f); lineTo(20f, 6f); lineTo(20f, 9.5f)
            cubicTo(18.6f, 9.5f, 17.5f, 10.6f, 17.5f, 12f); cubicTo(17.5f, 13.4f, 18.6f, 14.5f, 20f, 14.5f)
            lineTo(20f, 18f); lineTo(4f, 18f); lineTo(4f, 14.5f)
            cubicTo(5.4f, 14.5f, 6.5f, 13.4f, 6.5f, 12f); cubicTo(6.5f, 10.6f, 5.4f, 9.5f, 4f, 9.5f)
            close()
            moveTo(14f, 6.5f); lineTo(14f, 8f)
            moveTo(14f, 11.25f); lineTo(14f, 12.75f)
            moveTo(14f, 16f); lineTo(14f, 17.5f)
        }

        fun check(color: Int) = Glyph(color) {
            moveTo(5f, 12.5f); lineTo(10f, 17.5f); lineTo(19f, 7.5f)
        }

        fun flame(color: Int) = Glyph(color) {
            moveTo(12f, 20.5f)
            cubicTo(8.4f, 20.5f, 5.8f, 18f, 5.8f, 14.8f)
            cubicTo(5.8f, 11f, 9.2f, 9.6f, 9.6f, 3.8f)
            cubicTo(12.4f, 5.6f, 13.6f, 8.2f, 13.1f, 10.9f)
            cubicTo(14.3f, 10.3f, 15.1f, 9.2f, 15.4f, 8f)
            cubicTo(17.2f, 9.7f, 18.2f, 12.2f, 18.2f, 14.8f)
            cubicTo(18.2f, 18f, 15.6f, 20.5f, 12f, 20.5f)
            close()
        }

        fun quality(color: Int) = Glyph(color) {
            addRoundRect(3.5f, 5.5f, 20.5f, 18.5f, 2.5f, 2.5f, Path.Direction.CW)
            moveTo(7f, 9.5f); lineTo(7f, 14.5f); moveTo(7f, 12f); lineTo(10f, 12f); moveTo(10f, 9.5f); lineTo(10f, 14.5f)
            moveTo(13f, 9.5f); lineTo(13f, 14.5f); lineTo(15f, 14.5f)
            cubicTo(16.4f, 14.5f, 17.3f, 13.4f, 17.3f, 12f); cubicTo(17.3f, 10.6f, 16.4f, 9.5f, 15f, 9.5f); close()
        }

        fun clock(color: Int) = Glyph(color) {
            addCircle(12f, 12f, 8.5f, Path.Direction.CW)
            moveTo(12f, 7.5f); lineTo(12f, 12f); lineTo(15f, 14f)
        }

        fun live(color: Int) = Glyph(color) {
            addRoundRect(3.5f, 6.5f, 20.5f, 17.5f, 3f, 3f, Path.Direction.CW)
            addCircle(12f, 12f, 2f, Path.Direction.CW)
            moveTo(7.5f, 9.5f); cubicTo(6.6f, 11f, 6.6f, 13f, 7.5f, 14.5f)
            moveTo(16.5f, 9.5f); cubicTo(17.4f, 11f, 17.4f, 13f, 16.5f, 14.5f)
        }

        fun bag(color: Int) = Glyph(color) {
            moveTo(5f, 8.5f); lineTo(19f, 8.5f); lineTo(18f, 20f); lineTo(6f, 20f); close()
            moveTo(9f, 8.5f); lineTo(9f, 7f); cubicTo(9f, 5.3f, 10.3f, 4f, 12f, 4f); cubicTo(13.7f, 4f, 15f, 5.3f, 15f, 7f); lineTo(15f, 8.5f)
        }

        fun coin(color: Int) = Glyph(color) {
            addCircle(12f, 12f, 8f, Path.Direction.CW)
            moveTo(12f, 7f); lineTo(12f, 17f)
            moveTo(14.5f, 9.5f); cubicTo(14f, 8.7f, 13.1f, 8.5f, 12f, 8.5f); cubicTo(10.6f, 8.5f, 9.5f, 9.2f, 9.5f, 10.3f)
            cubicTo(9.5f, 12.8f, 14.5f, 11.2f, 14.5f, 13.7f); cubicTo(14.5f, 14.8f, 13.4f, 15.5f, 12f, 15.5f); cubicTo(10.9f, 15.5f, 9.9f, 15.2f, 9.4f, 14.4f)
        }

        fun fish(color: Int) = Glyph(color) {
            moveTo(3f, 12f); cubicTo(5.4f, 8.4f, 8.4f, 6.5f, 12f, 6.5f); cubicTo(15.6f, 6.5f, 18.5f, 8.5f, 20.5f, 12f)
            cubicTo(18.5f, 15.5f, 15.6f, 17.5f, 12f, 17.5f); cubicTo(8.4f, 17.5f, 5.4f, 15.6f, 3f, 12f); close()
            moveTo(3f, 12f); lineTo(1.5f, 8.5f); moveTo(3f, 12f); lineTo(1.5f, 15.5f)
            addCircle(16f, 11f, 0.6f, Path.Direction.CW)
        }

        fun bubble(color: Int) = Glyph(color) {
            addRoundRect(3.5f, 4.5f, 20.5f, 15.5f, 3f, 3f, Path.Direction.CW)
            moveTo(9f, 15.5f); lineTo(12f, 19.5f); lineTo(15f, 15.5f)
        }

        fun gamepad(color: Int) = Glyph(color) {
            addRoundRect(2.5f, 6.5f, 21.5f, 17.5f, 5.5f, 5.5f, Path.Direction.CW)
            moveTo(8f, 10f); lineTo(8f, 14f)
            moveTo(6f, 12f); lineTo(10f, 12f)
            addCircle(14.5f, 13.2f, 0.6f, Path.Direction.CW)
            addCircle(17.2f, 10.8f, 0.6f, Path.Direction.CW)
        }

        fun dock(color: Int) = Glyph(color) {
            addRoundRect(5.5f, 2.5f, 18.5f, 21.5f, 2.5f, 2.5f, Path.Direction.CW)
            addRoundRect(7.5f, 15.5f, 16.5f, 19f, 1.75f, 1.75f, Path.Direction.CW)
        }

        fun moon(color: Int) = Glyph(color) {
            moveTo(19.5f, 14.5f)
            cubicTo(16.5f, 16f, 12.3f, 15.2f, 10.2f, 12.6f)
            cubicTo(8.3f, 10.2f, 8f, 6.8f, 9.5f, 4.5f)
            cubicTo(5.9f, 5.4f, 3.5f, 8.7f, 3.8f, 12.4f)
            cubicTo(4.1f, 16.9f, 8f, 20.3f, 12.5f, 20.2f)
            cubicTo(15.6f, 20.1f, 18.3f, 17.8f, 19.5f, 14.5f)
            close()
        }

        fun ghost(color: Int) = Glyph(color) {
            moveTo(5.5f, 20f); lineTo(5.5f, 11f)
            cubicTo(5.5f, 7f, 8.4f, 4f, 12f, 4f)
            cubicTo(15.6f, 4f, 18.5f, 7f, 18.5f, 11f); lineTo(18.5f, 20f)
            lineTo(16.3f, 18.3f); lineTo(14.2f, 20f); lineTo(12f, 18.3f); lineTo(9.8f, 20f); lineTo(7.7f, 18.3f); close()
            moveTo(9.7f, 10.5f); lineTo(9.7f, 11.5f)
            moveTo(14.3f, 10.5f); lineTo(14.3f, 11.5f)
        }

        fun more(color: Int) = Glyph(color, 2.8f) {
            moveTo(5.5f, 12f); lineTo(5.51f, 12f)
            moveTo(12f, 12f); lineTo(12.01f, 12f)
            moveTo(18.5f, 12f); lineTo(18.51f, 12f)
        }

        fun trash(color: Int) = Glyph(color) {
            moveTo(4.5f, 6.5f); lineTo(19.5f, 6.5f)
            moveTo(9.5f, 6.5f); lineTo(9.5f, 4.5f); lineTo(14.5f, 4.5f); lineTo(14.5f, 6.5f)
            moveTo(6.5f, 6.5f); lineTo(7.5f, 19.5f); lineTo(16.5f, 19.5f); lineTo(17.5f, 6.5f)
            moveTo(10.2f, 10f); lineTo(10.5f, 16f)
            moveTo(13.8f, 10f); lineTo(13.5f, 16f)
        }

        fun opacity(color: Int) = Glyph(color) {
            addRoundRect(4f, 4f, 20f, 20f, 3f, 3f, Path.Direction.CW)
            moveTo(4f, 12f); lineTo(20f, 12f)
            moveTo(12f, 4f); lineTo(12f, 20f)
            moveTo(4f, 8f); lineTo(8f, 4f); moveTo(12f, 8f); lineTo(16f, 4f)
            moveTo(8f, 16f); lineTo(12f, 12f); moveTo(16f, 16f); lineTo(20f, 12f)
        }

        fun info(color: Int) = Glyph(color) {
            addCircle(12f, 12f, 8.5f, Path.Direction.CW)
            moveTo(12f, 11f); lineTo(12f, 16.5f)
            moveTo(12f, 7.6f); lineTo(12f, 7.7f)
        }

        fun eye(color: Int) = Glyph(color) {
            moveTo(2.5f, 12f)
            cubicTo(4.8f, 7.8f, 8.1f, 5.8f, 12f, 5.8f)
            cubicTo(15.9f, 5.8f, 19.2f, 7.8f, 21.5f, 12f)
            cubicTo(19.2f, 16.2f, 15.9f, 18.2f, 12f, 18.2f)
            cubicTo(8.1f, 18.2f, 4.8f, 16.2f, 2.5f, 12f)
            close()
            addCircle(12f, 12f, 3f, Path.Direction.CW)
        }

        fun lock(color: Int) = Glyph(color) {
            addRoundRect(5.5f, 10.5f, 18.5f, 20f, 2.5f, 2.5f, Path.Direction.CW)
            moveTo(8.5f, 10.5f); lineTo(8.5f, 7.5f)
            cubicTo(8.5f, 5.5f, 10f, 4f, 12f, 4f)
            cubicTo(14f, 4f, 15.5f, 5.5f, 15.5f, 7.5f)
            lineTo(15.5f, 10.5f)
            moveTo(12f, 14f); lineTo(12f, 16.5f)
        }

        fun person(color: Int) = Glyph(color) {
            addCircle(12f, 8.5f, 3.8f, Path.Direction.CW)
            moveTo(4.5f, 20f)
            cubicTo(5.2f, 16.3f, 8.3f, 14f, 12f, 14f)
            cubicTo(15.7f, 14f, 18.8f, 16.3f, 19.5f, 20f)
        }

        fun chart(color: Int) = Glyph(color) {
            moveTo(4f, 20f); lineTo(20f, 20f)
            moveTo(7f, 16f); lineTo(7f, 12f)
            moveTo(12f, 16f); lineTo(12f, 6f)
            moveTo(17f, 16f); lineTo(17f, 9f)
        }

        fun palette(color: Int) = Glyph(color) {
            moveTo(12f, 3.5f)
            cubicTo(7.3f, 3.5f, 3.5f, 7.3f, 3.5f, 12f)
            cubicTo(3.5f, 16.7f, 7.3f, 20.5f, 12f, 20.5f)
            cubicTo(13.2f, 20.5f, 13.8f, 19.6f, 13.4f, 18.6f)
            cubicTo(13f, 17.6f, 13.6f, 16.5f, 14.8f, 16.5f)
            lineTo(16.5f, 16.5f)
            cubicTo(18.7f, 16.5f, 20.5f, 14.7f, 20.5f, 12.5f)
            cubicTo(20.5f, 7.5f, 16.7f, 3.5f, 12f, 3.5f)
            close()
            addCircle(8f, 11f, 1f, Path.Direction.CW)
            addCircle(11f, 7.5f, 1f, Path.Direction.CW)
            addCircle(15.5f, 8.5f, 1f, Path.Direction.CW)
        }

        fun text(color: Int) = Glyph(color) {
            moveTo(5f, 6.5f); lineTo(5f, 4.5f); lineTo(19f, 4.5f); lineTo(19f, 6.5f)
            moveTo(12f, 4.5f); lineTo(12f, 19.5f)
            moveTo(9f, 19.5f); lineTo(15f, 19.5f)
        }

        fun search(color: Int) = Glyph(color) {
            addCircle(11f, 11f, 6f, Path.Direction.CW)
            moveTo(15.5f, 15.5f); lineTo(20f, 20f)
        }
    }
}
