package app.riba.feature.theme

/**
 * How one theme changes TikTok's colours.
 *
 * TikTok's colours fall into families: its brand red with its lighter and
 * darker shades, its cyan, its greys, and the rest (warning orange, info blue,
 * streak and gift colours), which stay as they are. A theme gives the red
 * family an accent palette, the cyan family a second one and the greys a
 * neutral one; each shade keeps its place on its palette (a light pink stays
 * a light tint of the new accent).
 *
 * [themed] is for TikTok's theme attributes, whose light and dark colours are
 * known apart: there Material 3 also moves greys onto its surface scale and
 * gives each TUX token its Material role. [plain] is for colours whose mode
 * is not known (colour resources, colours set from code): families only,
 * each shade at its own lightness.
 */
internal class Recolor(
    /** The new home of TikTok's red, with the colour TikTok's own red becomes (light, dark). */
    private val accent: Family?,
    private val accent2: Family?,
    private val neutral: TonalPalette?,
    /** Material roles per mode, or null for the TikTok theme. */
    private val light: Scheme?,
    private val dark: Scheme?,
    private val tokens: Map<Int, String>,
) {
    class Family(val palette: TonalPalette, val anchorTone: Double, val anchorChroma: Double)

    /** Every colour this produced: never changed again (a colour TikTok read from us comes back through setters). */
    private val produced = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Int, Boolean>())
    private val plainCache = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    /** The replacement of theme attribute [attr] whose TikTok colour in this mode is [color]. */
    fun themed(attr: Int, color: Int, dark: Boolean): Int {
        val scheme = if (dark) this.dark else light
        val out = scheme?.let { s -> tokens[attr]?.let { role(it, color, s) } } ?: mapped(color, scheme)
        produced += out
        return out
    }

    /** The replacement of [color] where the mode is known but not which token it is (Compose palettes). */
    fun themedValue(color: Int, dark: Boolean): Int {
        if (color ushr 24 == 0 || color in produced) return color
        return mapped(color, if (dark) this.dark else light).also { produced += it }
    }

    /** The replacement of [color], the colour of TUX token [token] in this mode (Compose palettes whose fields are named). */
    fun themedToken(token: String, color: Int, dark: Boolean): Int {
        val scheme = if (dark) this.dark else light
        val out = scheme?.let { role(token, color, it) } ?: mapped(color, scheme)
        produced += out
        return out
    }

    /** Marks [color] as final: [plain] and [themedValue] give it back unchanged from now on. */
    fun keep(color: Int): Int {
        produced += color
        return color
    }

    /** The replacement of a colour from code or a colour resource. */
    fun plain(color: Int): Int {
        if (color ushr 24 == 0 || color in produced) return color
        return plainCache.getOrPut(color) { mapped(color, null).also { if (it != color) produced += it } }
    }

    private fun mapped(color: Int, scheme: Scheme?): Int {
        if (color ushr 24 == 0) return color
        val lch = Tones.lch(color)
        val family = family(lch)
        val out = when (family) {
            RED -> accent?.let { shade(it, lch, BRAND_TONE, BRAND_CHROMA) }
            CYAN -> accent2?.let { shade(it, lch, CYAN_TONE, CYAN_CHROMA) }
            GREY -> neutral?.let { n ->
                val tone = scheme?.neutralTone(lch.l) ?: lch.l
                n.tone(tone)
            }
            else -> null
        } ?: return color
        return Tones.withAlpha(out, color)
    }

    /** A shade of TikTok's colour moved to [f]: TikTok's own colour lands on the anchor, the rest keep their distance on the tone scale. */
    private fun shade(f: Family, lch: Tones.Lch, fromTone: Double, fromChroma: Double): Int {
        val t = lch.l
        val tone = if (t <= fromTone) t / fromTone * f.anchorTone
        else f.anchorTone + (t - fromTone) / (100 - fromTone) * (100 - f.anchorTone)
        val chroma = f.anchorChroma * (lch.c / fromChroma).coerceAtMost(1.3)
        return Tones.argb(tone, chroma, f.palette.hue)
    }

    /** The Material role of a TUX token, or null to treat it as any colour. */
    private fun role(token: String, color: Int, s: Scheme): Int? {
        fun keep(c: Int) = Tones.withAlpha(c, color)
        fun alpha(c: Int, a: Int) = (c and 0xFFFFFF) or (a shl 24)
        return when (token) {
            "UIPageFlat1" -> s.surface
            "UIPageFlat1Elevated" -> s.containerLow
            "UIPageFlat2" -> s.container
            "UIPageFlat2Elevated", "UIPageFlat3" -> s.containerHigh
            "UIPageFlat3Elevated" -> s.containerHighest
            // Grouped lists as Android's own settings draw them: bright cards on a container page.
            "UIPageGrouped1" -> s.container
            "UIPageGrouped1Elevated" -> s.containerLow
            "UIPageGrouped2" -> s.surfaceBright
            "UIPageGrouped2Elevated", "UIPageGrouped3" -> s.containerHigh
            "UIPageGrouped3Elevated" -> s.containerHighest
            "UISheetFlat1", "UISheetGrouped1" -> s.containerLow
            "UISheetFlat1Elevated", "UISheetFlat2", "UISheetGrouped1Elevated" -> s.container
            "UISheetFlat2Elevated", "UISheetFlat3", "UISheetGrouped2" -> s.containerHigh
            "UISheetFlat3Elevated", "UISheetGrouped2Elevated", "UISheetGrouped3", "UISheetGrouped3Elevated" -> s.containerHighest
            "UIBackgroundElevated" -> s.containerHigh
            "UIText1", "UIText1Display" -> s.onSurface
            "UIText2" -> s.onSurfaceVariant
            "UIText3" -> s.outline
            "UITextPlaceholder" -> alpha(s.onSurfaceVariant, 0xB3)
            "UITextPrimary", "UITextPrimaryDisplay" -> s.primary
            "UITextSecondary", "UITextSecondaryDisplay" -> s.tertiary
            "UITextDanger", "UITextDangerDisplay" -> s.error
            "UIShapePrimary" -> s.primary
            "UIShapePrimary2", "UIShapePrimary3", "UIShapePrimary4", "UIShapePrimary5" -> keep(s.primary)
            "UIShapeText1OnPrimary" -> s.onPrimary
            "UIShapeText2OnPrimary" -> alpha(s.onPrimary, 0xCC)
            "UIShapeSecondary", "UIShapeSecondaryMuted" -> s.tertiary
            "UIShapeSecondary2", "UIShapeSecondary3", "UIShapeSecondary4", "UIShapeSecondary5",
            "UIShapeSecondaryMuted2", "UIShapeSecondaryMuted3", "UIShapeSecondaryMuted4", "UIShapeSecondaryMuted5" -> keep(s.tertiary)
            "UIShapeText1OnSecondary", "UIShapeText1OnSecondaryMuted" -> s.onTertiary
            "UIShapeText2OnSecondary", "UIShapeText2OnSecondaryMuted" -> alpha(s.onTertiary, 0xCC)
            "UIShapeTextOnSecondary2Or3", "UIShapeTextOnSecondary4Or5",
            "UIShapeTextOnSecondaryMuted2Or3", "UIShapeTextOnSecondaryMuted4Or5" -> s.onTertiaryContainer
            "UIShapeNeutral" -> s.onSurface
            "UIShapeNeutral2", "UIShapeNeutral3", "UIShapeNeutral4" -> keep(s.onSurface)
            "UIShapeText1OnNeutral" -> s.surface
            "UIShapeText2OnNeutral" -> keep(s.surface)
            "UIShapeDanger" -> s.error
            "UIShapeDanger2", "UIShapeDanger3", "UIShapeDanger4" -> keep(s.error)
            "UIShapeText1OnDanger" -> s.onError
            "UIShapeText2OnDanger" -> alpha(s.onError, 0xCC)
            else -> when {
                // Over photos and videos, and colours with a meaning of their own: as TikTok has them.
                token.startsWith("UIImageOverlay") || token.startsWith("UISheetBackdrop") || token.startsWith("Feed") ||
                    token.startsWith("Social") || token.startsWith("Shadow") || token.startsWith("LIVE") -> color
                else -> null
            }
        }
    }

    private fun family(lch: Tones.Lch): Int = when {
        lch.c < 3 || (lch.l < 20 && lch.c < 10) -> GREY
        lch.c > 10 && lch.h in 12.0..30.0 -> RED
        lch.c > 12 && lch.h in 190.0..240.0 -> CYAN
        else -> OTHER
    }

    companion object {
        private const val GREY = 1
        private const val RED = 2
        private const val CYAN = 3
        private const val OTHER = 0

        /** TikTok's red (#FE2C55) and cyan (#20D5EC) in L*C*h: the shades of each family are measured from these. */
        private const val BRAND_TONE = 55.6
        private const val BRAND_CHROMA = 82.3
        private const val CYAN_TONE = 78.4
        private const val CYAN_CHROMA = 41.0

        /** A family whose TikTok colour becomes [color] exactly. */
        fun familyOf(color: Int): Family {
            val lch = Tones.lch(color or (0xFF shl 24))
            return Family(TonalPalette(lch.h, lch.c), lch.l, lch.c)
        }

        /** A family on [palette] whose TikTok colour becomes its tone [tone]. */
        fun familyOn(palette: TonalPalette, tone: Double) = Family(palette, tone, palette.chroma)
    }
}
