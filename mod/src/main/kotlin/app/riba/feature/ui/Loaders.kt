package app.riba.feature.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.feature.theme.ThemeEngine
import app.riba.hook.Hooks
import app.riba.ui.Palette
import app.riba.ui.Pick
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/**
 * TikTok's loading dots (two balls, red and cyan) drawn the way the user
 * chose (LoaderArt): Material 3's changing shapes, three dots or a picture.
 *
 * The balls are one View (anchor "loader.balls": the class holding a
 * DoubleColorBallAnimationViewExperimentService, a real name). Its onDraw is
 * replaced; setProgress(float) (real) says it is being pulled down (a list's
 * refresh) and how far. Without a recent setProgress it is loading. TikTok's
 * own onDraw still runs, on a canvas that keeps nothing: ours is drawn only
 * when it drew (TikTok hides its balls by stopping them, not always by hiding
 * the view) and its frame requests keep ours moving.
 */
object Loaders : Feature {
    override val id = "loader"

    /** setProgress calls closer than this keep it a pull; after it, it is loading. */
    private const val PULL_MS = 250L

    private val pulls = Collections.synchronizedMap(WeakHashMap<View, Pair<Float, Long>>())
    private var bitmap: Bitmap? = null
    private var bitmapLoaded = false

    fun file(context: Context) = File(context.filesDir, "riba/loader.img")

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        val classes = env.target.anchor("loader.balls")?.split(',')?.mapNotNull(env::findClass).orEmpty()
        if (classes.isEmpty()) return false.also { Diary.w(id, "no loading balls (anchor loader.balls)") }
        val hooked = classes.sumOf { cls ->
            var n = 0
            runCatching { cls.getDeclaredMethod("onDraw", Canvas::class.java) }.getOrNull()?.let { m ->
                if (Hooks.before(m) { call ->
                        val style = style()
                        if (style == LoaderArt.Style.TIKTOK) return@before
                        val view = call.thisObject as? View ?: return@before
                        val look = look(view.context, style)
                        val canvas = call.args[0] as? Canvas ?: return@before
                        // TikTok's own onDraw says whether the balls are up: it draws only while
                        // loading or pulled (stopped, it draws nothing and asks for no more frames).
                        // It draws on a canvas that keeps nothing; ours goes on the real one when it drew.
                        probe.drew = false
                        call.args[0] = probe
                        runCatching { call.invokeOriginal() }.onFailure { Diary.e(id, "tiktok draw", it) }
                        call.args[0] = canvas
                        call.result = null
                        if (probe.drew) runCatching { draw(view, canvas, look) }.onFailure { Diary.e(id, "draw", it) }
                    } != null) n++
            }
            runCatching { cls.getDeclaredMethod("setProgress", java.lang.Float.TYPE) }.getOrNull()?.let { m ->
                if (Hooks.after(m) { call ->
                        val view = call.thisObject as? View ?: return@after
                        pulls[view] = (call.args[0] as Float) to SystemClock.uptimeMillis()
                    } != null) n++
            }
            n
        }
        Diary.i(id, "$hooked hook(s) on ${classes.size} loader class(es)")
        return hooked > 0
    }

    private val drawn = Collections.synchronizedSet(HashSet<String>())

    private fun draw(view: View, canvas: Canvas, look: LoaderArt.Look) {
        if (drawn.add(view.javaClass.name)) Diary.i(id, "drawing ${view.javaClass.name} (${look.style.key})")
        val now = SystemClock.uptimeMillis()
        val pull = pulls[view]?.takeIf { now - it.second < PULL_MS }?.first
        val w = view.width - view.paddingLeft - view.paddingRight
        val h = view.height - view.paddingTop - view.paddingBottom
        if (w <= 0 || h <= 0) return
        val box = minOf(w, h).toFloat()
        LoaderArt.draw(canvas, view.paddingLeft + w / 2f, view.paddingTop + h / 2f, box, now, pull, look)
    }

    /** Main thread only (onDraw). */
    private val probe = Probe()

    /** A canvas that draws nothing and notes whether anything was drawn on it. */
    private class Probe : Canvas() {
        var drew = false

        override fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint) {
            drew = true
        }

        @Suppress("DEPRECATION")
        override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?, saveFlags: Int): Int {
            drew = true
            return 1
        }

        override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int {
            drew = true
            return 1
        }

        override fun restoreToCount(saveCount: Int) {}
    }

    /** Read the settings again (the page changed them). */
    fun reload() {
        bitmap = null
        bitmapLoaded = false
    }

    /** What to draw in [context] (TIKTOK only in previews: in TikTok its own view draws it). */
    fun look(context: Context, style: LoaderArt.Style = style()): LoaderArt.Look {
        val dark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        if (style == LoaderArt.Style.IMAGE && !bitmapLoaded) {
            bitmap = Pick.load(file(context), 256)
            bitmapLoaded = true
        }
        val tiktok = style == LoaderArt.Style.TIKTOK
        return LoaderArt.Look(
            style = style,
            color = if (tiktok) Palette.PINK else ThemeEngine.accent(dark) ?: Palette.PINK,
            second = if (tiktok) Palette.CYAN else ThemeEngine.tertiary(dark) ?: Palette.CYAN,
            image = bitmap,
            motion = motion(),
            size = Prefs.loaderSize / 100f,
            speed = Prefs.loaderSpeed / 100f,
        )
    }

    fun style() = LoaderArt.Style.entries.firstOrNull { it.key == Prefs.loaderStyle } ?: LoaderArt.Style.TIKTOK

    fun motion() = LoaderArt.Motion.entries.firstOrNull { it.key == Prefs.loaderMotion } ?: LoaderArt.Motion.SPIN
}
