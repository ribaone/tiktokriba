package app.riba.feature.server

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Keeps a styled name readable: a colour too close to the background it is
 * drawn on (dark blue on the dark theme, pale yellow on the light one) is
 * moved toward the colour TikTok draws names in there, just as far as needed.
 * The server cannot do this: it does not know whose theme the name is seen in.
 */
object Contrast {
    /** Enough to read a name at a glance (WCAG asks as much for large text). */
    const val MIN_RATIO = 3.0

    private const val DARK_BACKGROUND = 0xFF121212.toInt()
    private const val LIGHT_BACKGROUND = 0xFFFFFFFF.toInt()

    /** Relative luminance (WCAG) of an RGB colour. */
    fun luminance(color: Int): Double {
        fun channel(shift: Int): Double {
            val c = ((color shr shift) and 0xFF) / 255.0
            return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    fun ratio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    /** The background a name drawn in [ink] is on: light ink means a dark theme (or a video). */
    fun background(ink: Int) = if (luminance(ink) > 0.4) DARK_BACKGROUND else LIGHT_BACKGROUND

    /** [color], or the least step of it toward [ink] that reads on [ink]'s background. */
    fun readable(color: Int, ink: Int): Int {
        val back = background(ink)
        if (ratio(color, back) >= MIN_RATIO) return color
        for (step in 1..10) {
            val mixed = mix(color, ink, step / 10f)
            if (ratio(mixed, back) >= MIN_RATIO) return mixed
        }
        return ink or (0xFF shl 24)
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int): Int {
            val x = (a shr shift) and 0xFF
            val y = (b shr shift) and 0xFF
            return (x + (y - x) * t).toInt().coerceIn(0, 255) shl shift
        }
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
}
