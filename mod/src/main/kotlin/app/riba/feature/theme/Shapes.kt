package app.riba.feature.theme

import android.content.res.Resources
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.util.Collections
import java.util.WeakHashMap

/**
 * Material 3 shapes: TikTok's nearly square corners on Material's corner scale.
 *
 * TikTok's buttons, fields, tags and cards are mostly GradientDrawables with
 * small corner radii (2 to 8dp) and its sheets and dialogs 8 to 16dp. Material
 * has extra-small 4dp, small 8dp, medium 12dp, large 16dp, extra-large 28dp and
 * full (a pill). The radius TikTok asks for is remembered; when the shape gets
 * its size, a button-like shape (wide, at most 64dp tall) becomes a pill, and
 * anything else moves one step up Material's scale. Circles, hairlines and
 * shapes without corners stay.
 */
object Shapes : Feature {
    override val id = "shapes"

    /** Corner radius TikTok asked for, in px, per drawable; for corner arrays, the arrays. */
    private val asked = Collections.synchronizedMap(WeakHashMap<GradientDrawable, Any>())
    private val inside = ThreadLocal<Boolean>()
    private val density = Resources.getSystem().displayMetrics.density

    override fun wants(env: Env) = env.isMainProcess && Prefs.theme == ThemeEngine.MATERIAL

    override fun install(env: Env): Boolean {
        val cls = GradientDrawable::class.java
        var hooked = 0
        runCatching { cls.getMethod("setCornerRadius", Float::class.javaPrimitiveType) }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    if (inside.get() == true) return@after
                    val d = call.thisObject as GradientDrawable
                    asked[d] = call.args[0] as Float
                    reshape(d, d.bounds)
                } != null) hooked++
        }
        runCatching { cls.getMethod("setCornerRadii", FloatArray::class.java) }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call ->
                    if (inside.get() == true) return@after
                    val d = call.thisObject as GradientDrawable
                    (call.args[0] as? FloatArray)?.let { asked[d] = it.copyOf() } ?: asked.remove(d)
                    reshape(d, d.bounds)
                } != null) hooked++
        }
        runCatching { cls.getDeclaredMethod("onBoundsChange", Rect::class.java) }.getOrNull()?.let { m ->
            if (Hooks.after(m) { call -> reshape(call.thisObject as GradientDrawable, call.args[0] as Rect) } != null) hooked++
        }
        Diary.i(id, "Material shapes, $hooked hooks")
        return hooked > 0
    }

    private fun reshape(d: GradientDrawable, bounds: Rect) {
        val w = bounds.width()
        val h = bounds.height()
        if (w <= 0 || h <= 0) return
        // Shapes from XML (and copies of them) carry their corners in a shared state:
        // read them the first time, then work on an own copy of the state.
        val want = asked[d] ?: (runCatching { d.cornerRadii }.getOrNull()?.copyOf() ?: d.cornerRadius.takeIf { it > 0f })?.also { asked[d] = it } ?: return
        inside.set(true)
        try {
            d.mutate()
            when (want) {
                is Float -> d.cornerRadius = radius(want, w, h)
                is FloatArray -> {
                    // The same corners all round: as one radius; sheets (top corners only) keep their bottom.
                    d.cornerRadii = FloatArray(want.size) { i -> if (want[i] <= 0f) 0f else radius(want[i], w, h) }
                }
            }
        } catch (t: Throwable) {
            Diary.w(id, "could not reshape", t)
        } finally {
            inside.set(false)
        }
    }

    /** Material's radius for one TikTok asked for, on a shape [w] by [h] px. */
    private fun radius(r: Float, w: Int, h: Int): Float {
        val dp = r / density
        val min = minOf(w, h)
        return when {
            dp < 1.5f -> r
            r >= min / 2f - 1 -> r // already round
            dp <= 8f && w >= h * 2 && h <= 64 * density -> h / 2f // a button, a field, a tag: a pill
            dp <= 2.5f -> 4 * density
            dp <= 4.5f -> 8 * density
            dp <= 8.5f -> 12 * density
            dp <= 12.5f -> 16 * density
            else -> 28 * density
        }.coerceAtMost(min / 2f)
    }
}
