package app.riba.feature.theme

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.widget.CompoundButton
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.lang.reflect.Method

/**
 * TikTok's switches drawn as Material 3 switches.
 *
 * TikTok's View switches (TUX's and the plain ones) are AndroidX's SwitchCompat
 * under an obfuscated name (the patcher's "switch" anchor); its onDraw is
 * replaced for switches without text of their own. The drawing follows
 * SwitchCompat's thumb position (0 off to 1 on, animated by SwitchCompat), so
 * taps and drags work as before:
 *  - track 52 by 32dp (scaled down to fit a shorter switch), surface container
 *    highest with a 2dp outline when off, primary when on;
 *  - thumb 16dp in the outline colour when off, 24dp in on-primary when on,
 *    28dp while pressed, with a check in on-primary-container;
 *  - a disabled switch at 38%.
 * Colours blend with the thumb's position. Compose switches are not Views and
 * are not changed here.
 */
object M3Switch : Feature {
    override val id = "switch"

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        val cls = env.target.anchor("switch")?.let(env::findClass) ?: return false.also { Diary.w(id, "no switch class found") }
        val onDraw = runCatching { cls.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull() ?: return false
        val position = runCatching { cls.getDeclaredMethod("getThumbPosition").apply { isAccessible = true } }.getOrNull() ?: return false
        return Hooks.before(onDraw) { call ->
            val view = call.thisObject as? CompoundButton ?: return@before
            if (!view.text.isNullOrEmpty()) return@before
            val canvas = call.args[0] as? Canvas ?: return@before
            if (runCatching { draw(view, canvas, position) }.onFailure { Diary.w(id, "could not draw", it) }.getOrDefault(false)) call.result = null
        } != null
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val check = Path()

    private fun draw(view: CompoundButton, canvas: Canvas, position: Method): Boolean {
        val s = ThemeEngine.schemeFor(view.context) ?: return false
        val dp = view.resources.displayMetrics.density
        val left = view.paddingLeft.toFloat()
        val right = (view.width - view.paddingRight).toFloat()
        val top = view.paddingTop.toFloat()
        val bottom = (view.height - view.paddingBottom).toFloat()
        val h = minOf(32 * dp, bottom - top)
        if (h <= 0) return false
        val k = h / (32 * dp)
        val w = minOf(52 * dp * k, right - left)
        val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val trackLeft = if (rtl) left else right - w
        val trackTop = top + (bottom - top - h) / 2
        rect.set(trackLeft, trackTop, trackLeft + w, trackTop + h)

        val p = ((position.invoke(view) as? Float) ?: if (view.isChecked) 1f else 0f).coerceIn(0f, 1f)
        val alpha = if (view.isEnabled) 1f else 0.38f

        // Track.
        paint.style = Paint.Style.FILL
        paint.color = blend(s.containerHighest, s.primary, p, alpha)
        canvas.drawRoundRect(rect, h / 2, h / 2, paint)
        if (p < 1f) {
            val stroke = 2 * dp * k
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = stroke
            paint.color = withAlpha(s.outline, (1 - p) * alpha)
            rect.inset(stroke / 2, stroke / 2)
            canvas.drawRoundRect(rect, h / 2 - stroke / 2, h / 2 - stroke / 2, paint)
            rect.inset(-stroke / 2, -stroke / 2)
        }

        // Thumb.
        val on = if (rtl) 1 - p else p
        val cx = rect.left + h / 2 + (rect.width() - h) * on
        val cy = rect.centerY()
        val d = (if (view.isPressed) 28f else 16f + 8f * p) * dp * k
        paint.style = Paint.Style.FILL
        paint.color = blend(s.outline, s.onPrimary, p, alpha)
        canvas.drawCircle(cx, cy, d / 2, paint)

        // Check, coming in over the second half of the way.
        val ink = ((p - 0.5f) * 2).coerceIn(0f, 1f)
        if (ink > 0f) {
            val u = 16 * dp * k / 24
            check.reset()
            check.moveTo(cx + (5 - 12) * u, cy + (12.5f - 12) * u)
            check.lineTo(cx + (9.5f - 12) * u, cy + (17 - 12) * u)
            check.lineTo(cx + (19 - 12) * u, cy + (7.5f - 12) * u)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.4f * u
            paint.strokeCap = Paint.Cap.ROUND
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = withAlpha(s.onPrimaryContainer, ink * alpha)
            canvas.drawPath(check, paint)
        }
        return true
    }

    private fun blend(from: Int, to: Int, t: Float, alpha: Float): Int {
        fun ch(shift: Int) = (((from shr shift) and 0xFF) + (((to shr shift) and 0xFF) - ((from shr shift) and 0xFF)) * t).toInt()
        return Color.argb((255 * alpha).toInt(), ch(16), ch(8), ch(0))
    }

    private fun withAlpha(color: Int, a: Float) = (color and 0xFFFFFF) or ((255 * a).toInt().coerceIn(0, 255) shl 24)
}
