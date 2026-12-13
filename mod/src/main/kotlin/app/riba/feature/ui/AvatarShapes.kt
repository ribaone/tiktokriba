package app.riba.feature.ui

import android.graphics.Canvas
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.hook.Hooks
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The shape of every avatar: TikTok's circle, a Material 3 shape or the
 * hammer. TikTok's avatar views (SmartAvatarImageView and the other children
 * of its parent class) are clipped to the shape while they draw. Every shape
 * fits inside the circle TikTok already rounds the picture to, so nothing of
 * the picture is missing at the edges.
 */
object AvatarShapes : Feature {
    override val id = "avatarshape"

    enum class Shape(val key: String) {
        CIRCLE("circle"), SQUIRCLE("squircle"), COOKIE4("cookie4"), COOKIE6("cookie6"), COOKIE9("cookie9"), CLOVER("clover"),
        FLOWER("flower"), SUNNY("sunny"), BURST("burst"), PENTAGON("pentagon"), TRIANGLE("triangle"), GEM("gem"),
        ARCH("arch"), OVAL("oval"), HAMMER("hammer"),
    }

    private const val SAMPLES = 120
    private const val SMART_AVATAR = "com.ss.android.ugc.aweme.base.ui.SmartAvatarImageView"

    /** Asked on every avatar draw: kept here, not read from the preferences each time. */
    @Volatile private var current: Shape? = null

    fun shape() = current ?: (Shape.entries.firstOrNull { it.key == Prefs.avatarShape } ?: Shape.CIRCLE).also { current = it }

    /** Read the setting again (the page changed it). */
    fun reload() {
        current = null
    }

    override fun wants(env: Env) = env.isMainProcess

    /** Views being drawn now, with the canvas save count to go back to: only the outermost onDraw clips. */
    private val drawing = WeakHashMap<View, Int>()

    override fun install(env: Env): Boolean {
        val smart = env.findClass(SMART_AVATAR) ?: return false.also { Diary.w(id, "no $SMART_AVATAR") }
        val classes = listOfNotNull(smart.superclass, smart)
        var hooked = 0
        for (cls in classes) {
            val m = runCatching { cls.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull() ?: continue
            Hooks.before(m) { call ->
                val shape = shape()
                if (shape == Shape.CIRCLE) return@before
                val view = call.thisObject as? View ?: return@before
                val canvas = call.args[0] as? Canvas ?: return@before
                if (drawing.containsKey(view)) return@before
                val w = view.width - view.paddingLeft - view.paddingRight
                val h = view.height - view.paddingTop - view.paddingBottom
                if (w <= 0 || h <= 0) return@before
                drawing[view] = canvas.save()
                val side = minOf(w, h) / 2f
                canvas.clipPath(path(shape, view.paddingLeft + w / 2f, view.paddingTop + h / 2f, side))
            }?.let { hooked++ }
            Hooks.after(m) { call ->
                if (drawing.isEmpty()) return@after
                val view = call.thisObject as? View ?: return@after
                val canvas = call.args[0] as? Canvas ?: return@after
                // Only the hook that saved restores: the inner onDraw's after runs first and finds its class is not the outer one.
                if (call.member.declaringClass != outermost(view.javaClass, classes)) return@after
                drawing.remove(view)?.let { runCatching { canvas.restoreToCount(it) } }
            }?.let { hooked++ }
        }
        Diary.i(id, "$hooked hook(s), shape ${shape().key}")
        return hooked > 0
    }

    /** Of the hooked classes, the one whose onDraw [type] reaches first (the most derived). */
    private val outer = HashMap<Class<*>, Class<*>?>()
    private fun outermost(type: Class<*>, classes: List<Class<*>>) = outer.getOrPut(type) {
        var c: Class<*>? = type
        while (c != null) {
            if (c in classes) return@getOrPut c
            c = c.superclass
        }
        null
    }

    // --- Shapes ------------------------------------------------------------

    private val cache = HashMap<Shape, Path>()

    /** [shape] centred on ([cx], [cy]), [r] being the circle it fits in. Main thread. */
    fun path(shape: Shape, cx: Float, cy: Float, r: Float): Path {
        val unit = cache.getOrPut(shape) { unit(shape) }
        return Path(unit).apply {
            val m = android.graphics.Matrix()
            m.setScale(r, r)
            m.postTranslate(cx, cy)
            transform(m)
        }
    }

    /** The shape inside the unit circle, y down. */
    private fun unit(shape: Shape): Path = when (shape) {
        Shape.CIRCLE -> Path().apply { addCircle(0f, 0f, 1f, Path.Direction.CW) }
        Shape.SQUIRCLE -> Path().apply { addRoundRect(RectF(-0.8f, -0.8f, 0.8f, 0.8f), 0.32f, 0.32f, Path.Direction.CW) }
        Shape.COOKIE4 -> radial { a -> 1 + 0.12 * cos(4 * a) }
        Shape.COOKIE6 -> radial { a -> 1 + 0.08 * cos(6 * a) }
        Shape.COOKIE9 -> radial { a -> 1 + 0.06 * cos(9 * a) }
        Shape.CLOVER -> radial { a -> 1 + 0.24 * cos(4 * a) }
        Shape.FLOWER -> radial { a -> 1 + 0.14 * cos(8 * a) }
        Shape.SUNNY -> radial { a -> 1 + 0.05 * cos(8 * a) }
        Shape.BURST -> radial { a -> 1 + 0.1 * cos(12 * a) }
        Shape.PENTAGON -> radial { a -> 1 + 0.12 * cos(5 * a) }
        Shape.TRIANGLE -> radial { a -> 1 + 0.2 * cos(3 * a) }
        Shape.GEM -> radial { a -> 1 / Math.pow(Math.pow(abs(cos(a)), 1.3) + Math.pow(abs(sin(a)), 1.3), 1 / 1.3) }
        Shape.OVAL -> radial { a -> 1 / sqrt((sin(a) / 0.78) * (sin(a) / 0.78) + cos(a) * cos(a)) }
        Shape.ARCH -> Path().apply {
            moveTo(-0.7f, 0.55f)
            lineTo(-0.7f, -0.05f)
            arcTo(RectF(-0.7f, -0.75f, 0.7f, 0.65f), 180f, 180f, false)
            lineTo(0.7f, 0.55f)
            quadTo(0.7f, 0.7f, 0.55f, 0.7f)
            lineTo(-0.55f, 0.7f)
            quadTo(-0.7f, 0.7f, -0.7f, 0.55f)
            close()
        }
        // Two balls and a shaft up from them.
        Shape.HAMMER -> Path().apply {
            addCircle(-0.33f, 0.5f, 0.38f, Path.Direction.CW)
            addCircle(0.33f, 0.5f, 0.38f, Path.Direction.CW)
            addRoundRect(RectF(-0.28f, -0.94f, 0.28f, 0.5f), 0.28f, 0.28f, Path.Direction.CW)
        }
    }

    /** A shape given by its radius at each angle (0 pointing up), smoothed and scaled so the farthest point is on the circle. */
    private fun radial(f: (Double) -> Double): Path {
        val r = DoubleArray(SAMPLES) { f(2 * PI * it / SAMPLES) }
        val top = r.max()
        fun point(k: Int): Pair<Float, Float> {
            val i = k % SAMPLES
            val a = 2 * PI * i / SAMPLES - PI / 2
            val rr = r[i] / top
            return (rr * cos(a)).toFloat() to (rr * sin(a)).toFloat()
        }
        return Path().apply {
            val (x0, y0) = point(0)
            val (x1, y1) = point(1)
            moveTo((x0 + x1) / 2, (y0 + y1) / 2)
            for (k in 1..SAMPLES) {
                val (px, py) = point(k)
                val (nx, ny) = point(k + 1)
                quadTo(px, py, (px + nx) / 2, (py + ny) / 2)
            }
            close()
        }
    }
}
