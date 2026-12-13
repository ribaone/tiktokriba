package app.riba.ui

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.util.TypedValue
import app.riba.core.Diary

/**
 * The look of the mod's screen, read off the TikTok screen it opens over.
 *
 * TikTok's colours live in its obfuscated Compose theme, so they are not asked
 * for, they are measured: the settings screen is drawn into a small bitmap and
 * the page colour, the card colour and the cards' side margin are read from
 * its pixels; the text colour is what TikTok's own TuxTextView is given by the
 * theme. Whatever TikTok draws today, light or dark, is what the mod draws.
 */
class Palette(
    val dark: Boolean,
    /** The page behind the cards. */
    val background: Int,
    /** The cards rows sit on (equal to [background] when TikTok draws a flat list). */
    val card: Int,
    /** Horizontal margin of the cards, in px. */
    val inset: Int,
    val text: Int,
    val textSecondary: Int,
    val divider: Int,
    val ripple: Int,
    val accent: Int = app.riba.feature.theme.ThemeEngine.accent(dark) ?: PINK,
) {
    /** Text on [accent]: the Material scheme's on-primary when a theme is on (dark on a light accent), else white. */
    val onAccent: Int
        get() = app.riba.feature.theme.ThemeEngine.onAccent(dark) ?: Color.WHITE

    companion object {
        const val PINK = 0xFFFE2C55.toInt()
        const val CYAN = 0xFF25F4EE.toInt()

        /** Measured from [activity]'s current window; falls back to [basic] for anything it cannot read. */
        fun of(activity: Activity): Palette {
            val fallback = basic(activity)
            val sample = runCatching { Sample.take(activity) }
                .onFailure { Diary.w("ui", "could not measure the screen", it) }
                .getOrNull() ?: return fallback
            val dark = luminance(sample.background) < 0.5
            val text = Tux.textColor(activity)?.takeIf { contrast(it, sample.card) > 3.0 }
                ?: if (dark) Color.WHITE else 0xFF161823.toInt()
            Diary.i(
                "ui",
                "measured: page #%06x, card #%06x, inset %dpx, text #%06x".format(
                    sample.background and 0xFFFFFF, sample.card and 0xFFFFFF, sample.inset, text and 0xFFFFFF,
                ),
            )
            return Palette(
                dark = dark,
                background = sample.background,
                card = sample.card,
                inset = sample.inset.takeIf { sample.card != sample.background } ?: 0,
                text = text,
                textSecondary = withAlpha(text, 0x8F),
                divider = withAlpha(text, 0x1F),
                ripple = withAlpha(text, 0x14),
            )
        }

        /**
         * For sheets over any screen (where there is nothing to measure, e.g. a
         * video): light or dark after the text colour TikTok's theme gives TUX.
         */
        fun ofTheme(activity: Activity): Palette {
            val text = Tux.textColor(activity)
            val dark = text?.let { luminance(it) > 0.5 } ?: return basic(activity)
            val card = if (dark) 0xFF1E1E1E.toInt() else Color.WHITE
            return Palette(dark, card, card, 0, text, withAlpha(text, 0x8F), withAlpha(text, 0x1F), withAlpha(text, 0x14))
        }

        /**
         * For the mod's screen opened away from TikTok's settings (from a profile's
         * menu, a sheet): the look the settings screen measures to, light or dark
         * after TikTok's theme. Measuring there would catch whatever dims the screen.
         */
        fun settingsLike(activity: Activity): Palette {
            val text = Tux.textColor(activity)
            val dark = text?.let { luminance(it) > 0.5 } ?: return basic(activity)
            val inset = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 9f, activity.resources.displayMetrics).toInt()
            return Palette(
                dark = dark,
                background = if (dark) 0xFF121212.toInt() else 0xFFF5F5F5.toInt(),
                card = if (dark) 0xFF1E1E1E.toInt() else Color.WHITE,
                inset = inset,
                text = text,
                textSecondary = withAlpha(text, 0x8F),
                divider = withAlpha(text, 0x1F),
                ripple = withAlpha(text, 0x14),
            )
        }

        /** No measuring: plain light or dark, following the phone. */
        /**
         * Material 3 colours from the scheme ThemeEngine holds (the first-run
         * screen builds one for itself), or null when there is none.
         */
        fun material(activity: Activity): Palette? {
            val schemes = app.riba.feature.theme.ThemeEngine.schemes ?: return null
            val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val m = if (dark) schemes.second else schemes.first
            val dp16 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, activity.resources.displayMetrics).toInt()
            return Palette(
                dark = dark,
                background = m.surface,
                card = m.containerHigh,
                inset = dp16,
                text = m.onSurface,
                textSecondary = m.onSurfaceVariant,
                divider = m.outlineVariant,
                ripple = withAlpha(m.onSurface, 0x1F),
                accent = m.primary,
            )
        }

        fun basic(activity: Activity): Palette {
            val dark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val text = if (dark) Color.WHITE else 0xFF161823.toInt()
            val dp16 = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 16f, activity.resources.displayMetrics).toInt()
            return Palette(
                dark = dark,
                background = if (dark) 0xFF000000.toInt() else 0xFFF1F1F2.toInt(),
                card = if (dark) 0xFF1E1E1E.toInt() else Color.WHITE,
                inset = dp16,
                text = text,
                textSecondary = withAlpha(text, 0x8F),
                divider = withAlpha(text, 0x1F),
                ripple = withAlpha(text, 0x14),
            )
        }

        fun withAlpha(color: Int, alpha: Int) = (color and 0xFFFFFF) or (alpha shl 24)

        fun luminance(color: Int): Double =
            (0.2126 * Color.red(color) + 0.7152 * Color.green(color) + 0.0722 * Color.blue(color)) / 255.0

        private fun contrast(a: Int, b: Int): Double {
            val la = luminance(a) + 0.05
            val lb = luminance(b) + 0.05
            return maxOf(la, lb) / minOf(la, lb)
        }
    }
}

/** What the screen behind looks like, measured in its pixels. */
private class Sample(val background: Int, val card: Int, val inset: Int) {
    companion object {
        private const val SCALE = 4

        fun take(activity: Activity): Sample? {
            val root = activity.window?.decorView ?: return null
            if (root.width <= 0 || root.height <= 0) return null
            val w = root.width / SCALE
            val h = root.height / SCALE
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply {
                scale(1f / SCALE, 1f / SCALE)
                root.draw(this)
            }
            try {
                val top = h / 5
                val bottom = h * 9 / 10
                // The page: what the far left edge shows, below the bar.
                val background = mode((top until bottom).map { bitmap.getPixel(1, it) }) ?: return null
                // The cards: the most common colour down the middle that is not the page.
                val middle = (top until bottom).map { bitmap.getPixel(w / 2, it) }
                val others = middle.filter { !near(it, background) }
                val card = mode(others)?.takeIf { others.count { c -> near(c, it) } > middle.size / 4 } ?: background
                // The margin: walk in from the left on a row where the middle is card.
                var inset = 0
                if (card != background) {
                    val y = (top until bottom).firstOrNull { near(bitmap.getPixel(w / 2, it), card) }
                    if (y != null) inset = (0 until w / 2).firstOrNull { near(bitmap.getPixel(it, y), card) }?.times(SCALE) ?: 0
                }
                return Sample(opaque(background), opaque(card), inset)
            } finally {
                bitmap.recycle()
            }
        }

        private fun mode(colors: List<Int>): Int? =
            colors.groupingBy { it and 0xF8F8F8 }.eachCount().maxByOrNull { it.value }
                ?.let { best -> colors.first { (it and 0xF8F8F8) == best.key } }

        private fun near(a: Int, b: Int) =
            Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b)) +
                Math.abs(Color.blue(a) - Color.blue(b)) < 12

        private fun opaque(c: Int) = c or (0xFF shl 24)
    }
}
