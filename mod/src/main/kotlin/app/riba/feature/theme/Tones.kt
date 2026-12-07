package app.riba.feature.theme

import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Colour as people see it: CIE L*C*h (lightness, chroma, hue), from and to
 * sRGB. Material 3 builds its colours as tones (L*, 0 black to 100 white) of
 * a few hues; [Palette] does the same here. Material's own HCT measures hue
 * and chroma with CAM16; L*C*h is close enough for picking colours and keeps
 * this short.
 */
internal object Tones {
    class Lch(val l: Double, val c: Double, val h: Double)

    fun lch(argb: Int): Lch {
        val r = linear((argb shr 16) and 0xFF)
        val g = linear((argb shr 8) and 0xFF)
        val b = linear(argb and 0xFF)
        val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047
        val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
        val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883
        val fx = f(x)
        val fy = f(y)
        val fz = f(z)
        val l = 116 * fy - 16
        val a = 500 * (fx - fy)
        val bb = 200 * (fy - fz)
        return Lch(l, hypot(a, bb), (Math.toDegrees(atan2(bb, a)) + 360) % 360)
    }

    /** Lightness, 0..100. */
    fun tone(argb: Int) = lch(argb).l

    /** The colour of this lightness, chroma and hue, with chroma cut back until sRGB can show it. Opaque. */
    fun argb(l: Double, c: Double, h: Double): Int {
        val lc = l.coerceIn(0.0, 100.0)
        if (lc <= 0.0) return 0xFF000000.toInt()
        if (lc >= 100.0) return 0xFFFFFFFF.toInt()
        exact(lc, c, h)?.let { return it }
        var lo = 0.0
        var hi = c
        repeat(14) {
            val mid = (lo + hi) / 2
            if (exact(lc, mid, h) != null) lo = mid else hi = mid
        }
        return exact(lc, lo, h) ?: grey(lc)
    }

    private fun grey(l: Double): Int = exact(l, 0.0, 0.0) ?: 0xFF808080.toInt()

    /** The sRGB colour, or null when it falls outside sRGB. */
    private fun exact(l: Double, c: Double, h: Double): Int? {
        val hr = Math.toRadians(h)
        val a = c * cos(hr)
        val b = c * sin(hr)
        val fy = (l + 16) / 116
        val fx = fy + a / 500
        val fz = fy - b / 200
        val x = finv(fx) * 0.95047
        val y = finv(fy)
        val z = finv(fz) * 1.08883
        val r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z
        val g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z
        val bl = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z
        val e = 0.0005
        if (r < -e || r > 1 + e || g < -e || g > 1 + e || bl < -e || bl > 1 + e) return null
        return (0xFF shl 24) or (gamma(r) shl 16) or (gamma(g) shl 8) or gamma(bl)
    }

    private fun linear(c: Int): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun gamma(v: Double): Int {
        val c = v.coerceIn(0.0, 1.0)
        val s = if (c <= 0.0031308) c * 12.92 else 1.055 * c.pow(1 / 2.4) - 0.055
        return (s * 255).roundToInt().coerceIn(0, 255)
    }

    private fun f(t: Double) = if (t > 216.0 / 24389) cbrt(t) else (24389.0 / 27 * t + 16) / 116

    private fun finv(t: Double): Double {
        val t3 = t * t * t
        return if (t3 > 216.0 / 24389) t3 else (116 * t - 16) / (24389.0 / 27)
    }

    /** [argb] with the alpha of [alphaFrom]. */
    fun withAlpha(argb: Int, alphaFrom: Int) = (argb and 0xFFFFFF) or (alphaFrom and 0xFF000000.toInt())

    /** Distance between two hues in degrees, 0..180. */
    fun hueDistance(a: Double, b: Double): Double {
        val d = Math.abs(a - b) % 360
        return if (d > 180) 360 - d else d
    }
}

/** One hue at one chroma, at any tone: what Material calls a tonal palette. */
internal class TonalPalette(val hue: Double, val chroma: Double) {
    private val cache = IntArray(101)

    /** The colour of tone [t] (0..100), opaque. */
    fun tone(t: Int): Int {
        val i = t.coerceIn(0, 100)
        if (cache[i] == 0) cache[i] = Tones.argb(i.toDouble(), chroma, hue)
        return cache[i]
    }

    fun tone(t: Double): Int = Tones.argb(t, chroma, hue)

    fun shifted(degrees: Double, chroma: Double = this.chroma) = TonalPalette((hue + degrees + 360) % 360, chroma)

    companion object {
        fun of(argb: Int): TonalPalette {
            val lch = Tones.lch(argb)
            return TonalPalette(lch.h, lch.c)
        }
    }
}
