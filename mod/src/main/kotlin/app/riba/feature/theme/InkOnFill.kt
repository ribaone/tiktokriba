package app.riba.feature.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.TextView
import app.riba.core.Diary
import app.riba.core.Env
import app.riba.hook.Hooks

/**
 * Keeps TikTok's button labels readable on fills the theme recoloured.
 *
 * TikTok paints some labels on its brand red with an attribute that is plain
 * white in every one of its themes (the profile's "Follow" is one), so the theme
 * never sees it as "text on the accent". A Material 3 dark scheme turns the red
 * into a light pastel (tone 80), and white on it is barely seen. Material's own
 * answer is the "on primary" colour: dark on a light fill.
 *
 * TUX labels get their colour by attribute through TuxTextView.setTextColorRes
 * (real name). After each such call, the fill under the label is measured (the
 * middle of the nearest background, if it is solid); when the label stands out
 * from it less than 3:1, it gets the scheme's on-primary colour, or white on a
 * dark fill. Labels over translucent or no fills are left as TikTok made them.
 */
internal object InkOnFill {
    private const val TUX_TEXT = "com.bytedance.tux.input.TuxTextView"

    fun install(env: Env): Boolean {
        val cls = env.findClass(TUX_TEXT) ?: return false
        val m = runCatching { cls.getDeclaredMethod("setTextColorRes", Int::class.javaPrimitiveType) }.getOrNull()
            ?: return false.also { Diary.w("theme", "no TuxTextView.setTextColorRes") }
        return Hooks.after(m) { call ->
            val text = call.thisObject as? TextView ?: return@after
            // The fill is often set in the same pass, before or after the label: look once it is done.
            text.post { runCatching { fix(text) } }
        } != null
    }

    private fun fix(text: TextView) {
        val schemes = ThemeEngine.schemes ?: return
        val fill = fillBehind(text) ?: return
        val ink = text.currentTextColor
        if (contrast(ink, fill) >= 3.0) return
        val light = luminance(fill) > 0.4
        val better = if (light) schemes.second.onPrimary else Color.WHITE
        if (contrast(better, fill) <= contrast(ink, fill)) return
        text.setTextColor(ThemeEngine.fixed(better))
    }

    /** The solid colour in the middle of the nearest background at or above [view] (three levels up), or null. */
    private fun fillBehind(view: View): Int? {
        var v: View? = view
        repeat(4) {
            val node = v ?: return null
            val bg = node.background
            if (bg != null && node.width > 0 && node.height > 0) return centre(node, bg)
            v = node.parent as? View
        }
        return null
    }

    private fun centre(view: View, bg: android.graphics.drawable.Drawable): Int? {
        val bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.translate(-view.width / 2f, -view.height / 2f)
        bg.draw(canvas)
        val c = bitmap.getPixel(0, 0)
        bitmap.recycle()
        return c.takeIf { Color.alpha(it) >= 0xE0 }
    }

    /** WCAG relative luminance. */
    private fun luminance(color: Int): Double {
        fun lin(c: Int): Double = (c / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(Color.red(color)) + 0.7152 * lin(Color.green(color)) + 0.0722 * lin(Color.blue(color))
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a) + 0.05
        val lb = luminance(b) + 0.05
        return maxOf(la, lb) / minOf(la, lb)
    }
}
