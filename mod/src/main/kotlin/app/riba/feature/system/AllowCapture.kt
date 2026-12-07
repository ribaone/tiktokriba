package app.riba.feature.system

import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.feature.Feature
import app.riba.hook.Hooks

/**
 * Screenshots and screen recording everywhere.
 *
 * Android refuses to capture windows marked FLAG_SECURE (and secure
 * SurfaceViews, which video players can be). TikTok sets the flag on some of
 * its screens; here it never reaches a window: it is taken out of every
 * Window.setFlags / setAttributes, and SurfaceView.setSecure is always false.
 */
object AllowCapture : Feature {
    override val id = "capture"

    private const val SECURE = WindowManager.LayoutParams.FLAG_SECURE

    override fun install(env: Env): Boolean {
        var hooks = 0
        Hooks.before(Window::class.java.getMethod("setFlags", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)) { call ->
            call.args[0] = (call.args[0] as Int) and SECURE.inv()
        }?.let { hooks++ }
        Hooks.before(Window::class.java.getMethod("setAttributes", WindowManager.LayoutParams::class.java)) { call ->
            (call.args[0] as? WindowManager.LayoutParams)?.let { it.flags = it.flags and SECURE.inv() }
        }?.let { hooks++ }
        Hooks.before(SurfaceView::class.java.getMethod("setSecure", Boolean::class.javaPrimitiveType)) { call ->
            call.args[0] = false
        }?.let { hooks++ }
        Diary.i(id, "$hooks hooks")
        return hooks > 0
    }
}
