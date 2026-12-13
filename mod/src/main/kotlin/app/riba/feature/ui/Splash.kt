package app.riba.feature.ui

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.feature.Feature
import app.riba.feature.theme.ThemeEngine
import app.riba.ui.Palette
import app.riba.ui.Pick
import java.io.File

/**
 * A start screen of the user's own: the Riba logo or their picture, moving
 * as chosen (LoaderArt's motions), on a background of their choice, shown
 * over TikTok's main screen when the app starts cold, then faded out.
 * Android's own start screen (12+) is let go at once, so the two follow on.
 */
object Splash : Feature {
    override val id = "startscreen"

    private const val MAIN = "com.ss.android.ugc.aweme.main.MainActivity"
    private const val FADE_MS = 260L

    enum class Kind(val key: String) { TIKTOK("tiktok"), RIBA("riba"), IMAGE("image") }
    enum class Back(val key: String) { THEME("theme"), BLACK("black"), WHITE("white"), ACCENT("accent") }

    fun file(context: Context) = File(context.filesDir, "riba/splash.img")

    fun kind() = Kind.entries.firstOrNull { it.key == Prefs.splash } ?: Kind.TIKTOK
    fun back() = Back.entries.firstOrNull { it.key == Prefs.splashBack } ?: Back.THEME
    fun motion() = LoaderArt.Motion.entries.firstOrNull { it.key == Prefs.splashMotion } ?: LoaderArt.Motion.PULSE

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        if (kind() == Kind.TIKTOK) return true
        env.app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, state: Bundle?) {
                env.app.unregisterActivityLifecycleCallbacks(this)
                // Only a cold start straight into the feed, not a link opening another screen first.
                if (activity.javaClass.name != MAIN || state != null) return
                if (Build.VERSION.SDK_INT >= 31) runCatching { activity.splashScreen.setOnExitAnimationListener { it.remove() } }
                runCatching { show(activity) }.onFailure { Diary.e(id, "start screen", it) }
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
        return true
    }

    /** Puts the start screen over [activity] for the chosen time (also the page's preview). */
    fun show(activity: Activity, kind: Kind = kind()) {
        if (kind == Kind.TIKTOK) return
        val decor = activity.window.decorView as? ViewGroup ?: return
        val view = SplashView(activity, picture(activity, kind), background(activity), motion(), Prefs.splashSize / 100f)
        view.isClickable = true
        decor.addView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        decor.post { view.bringToFront() }
        view.postDelayed({
            view.animate().alpha(0f).setDuration(FADE_MS).withEndAction { (view.parent as? ViewGroup)?.removeView(view) }.start()
        }, Prefs.splashMillis.toLong())
    }

    private fun dark(context: Context) =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    fun background(context: Context, back: Back = back()): Int {
        val dark = dark(context)
        return when (back) {
            Back.THEME -> if (dark) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
            Back.BLACK -> 0xFF000000.toInt()
            Back.WHITE -> 0xFFFFFFFF.toInt()
            Back.ACCENT -> ThemeEngine.accent(dark) ?: Palette.PINK
        }
    }

    /** The logo (cut round) or the user's picture. */
    fun picture(context: Context, kind: Kind = kind()): Bitmap? = when (kind) {
        Kind.RIBA -> runCatching { context.assets.open("riba/logo.png").use(BitmapFactory::decodeStream) }.getOrNull()?.let(::round)
        Kind.IMAGE -> Pick.load(file(context), 1024)
        Kind.TIKTOK -> null
    }

    private fun round(b: Bitmap): Bitmap {
        val side = minOf(b.width, b.height)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(android.graphics.Matrix().apply { setTranslate(-(b.width - side) / 2f, -(b.height - side) / 2f) })
            }
        }
        Canvas(out).drawCircle(side / 2f, side / 2f, side / 2f, paint)
        return out
    }

    /** The background and the moving picture in the middle; [size] is its part of the screen's width. */
    class SplashView(
        context: Context,
        private val picture: Bitmap?,
        private val back: Int,
        motion: LoaderArt.Motion,
        private val size: Float,
    ) : View(context) {
        private val look = LoaderArt.Look(LoaderArt.Style.IMAGE, Palette.PINK, Palette.CYAN, picture, motion, 1f, 1f)
        private val start = SystemClock.uptimeMillis()

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(back)
            val box = minOf(width, height) * size
            LoaderArt.draw(canvas, width / 2f, height / 2f, box, SystemClock.uptimeMillis() - start, null, look)
            if (isAttachedToWindow) postInvalidateOnAnimation()
        }
    }
}
