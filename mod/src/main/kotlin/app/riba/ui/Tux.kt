package app.riba.ui

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.widget.TextView
import app.riba.core.Diary
import java.lang.reflect.Constructor
import java.lang.reflect.Method

/**
 * TikTok's own text, borrowed from its design system (TUX): TuxTextView with
 * TikTok's typeface and type scale, and the text colour TikTok's theme gives it.
 *
 * A TUX font is a number: the tens are the size step, the last digit the
 * weight (1 regular, 2 semibold, 3 bold). Without TUX (another TikTok, or a
 * screen shown while TikTok is stopped) a plain TextView gets the same scale.
 */
object Tux {
    object Font {
        const val LARGE = 13 // 24 bold
        const val TITLE = 32 // 17 semibold, nav bar titles
        const val BODY = 101 // 16 regular, cell titles
        const val BODY_SEMIBOLD = 102
        const val P1 = 41 // 15 regular
        const val P1_SEMIBOLD = 42
        const val P2 = 51 // 14 regular
        const val CAPTION = 61 // 13 regular
        const val CAPTION_SEMIBOLD = 62
        const val SMALL = 71 // 12 regular
    }

    private class Bridge(val constructor: Constructor<*>, val setFont: Method)

    private val bridge: Bridge? by lazy {
        runCatching {
            val cls = Class.forName("com.bytedance.tux.input.TuxTextView")
            Bridge(cls.getConstructor(Context::class.java), cls.getMethod("setTuxFont", Int::class.javaPrimitiveType))
        }.onFailure { Diary.w("ui", "no TuxTextView, using plain text", it) }.getOrNull()
    }

    /** A text view in TikTok's type: TuxTextView when [native], else a TextView on the same scale. */
    fun text(context: Context, font: Int, native: Boolean): TextView {
        if (native) {
            bridge?.let { b ->
                runCatching {
                    val view = b.constructor.newInstance(context) as TextView
                    b.setFont.invoke(view, font)
                    return view
                }.onFailure { Diary.w("ui", "TuxTextView failed", it) }
            }
        }
        return TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeOf(font))
            typeface = when (font % 10) {
                2 -> if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
                3 -> Typeface.DEFAULT_BOLD
                else -> Typeface.DEFAULT
            }
        }
    }

    /** The primary text colour of TikTok's current theme, as TUX applies it. */
    fun textColor(context: Context): Int? =
        bridge?.let { b -> runCatching { (b.constructor.newInstance(context) as TextView).currentTextColor }.getOrNull() }

    private fun sizeOf(font: Int): Float = when (font / 10) {
        1 -> 24f
        2 -> 20f
        3 -> 17f
        4 -> 15f
        5 -> 14f
        6 -> 13f
        7 -> 12f
        8 -> 11f
        9 -> 10f
        10, 11 -> 16f
        12 -> 32f
        else -> 16f
    }
}
