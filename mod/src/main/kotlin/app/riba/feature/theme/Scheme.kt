package app.riba.feature.theme

/**
 * Material 3 colour roles for one mode, as tones of five palettes (and red
 * for errors), after the Material 3 colour spec. [black] makes dark surfaces
 * pure black, for OLED screens.
 */
internal class Scheme(
    val dark: Boolean,
    val primaryPalette: TonalPalette,
    val secondaryPalette: TonalPalette,
    val tertiaryPalette: TonalPalette,
    val neutral: TonalPalette,
    val neutralVariant: TonalPalette,
    black: Boolean = false,
) {
    val errorPalette = TonalPalette(28.0, 75.0)
    private val blackDark = dark && black

    private fun p(pal: TonalPalette, light: Int, dark: Int) = pal.tone(if (this.dark) dark else light)
    private fun n(light: Int, dark: Int, black: Int) = if (blackDark) neutral.tone(black) else p(neutral, light, dark)

    val primary = p(primaryPalette, 40, 80)
    val onPrimary = p(primaryPalette, 100, 20)
    val primaryContainer = p(primaryPalette, 90, 30)
    val onPrimaryContainer = p(primaryPalette, 10, 90)
    val secondary = p(secondaryPalette, 40, 80)
    val onSecondary = p(secondaryPalette, 100, 20)
    val secondaryContainer = p(secondaryPalette, 90, 30)
    val onSecondaryContainer = p(secondaryPalette, 10, 90)
    val tertiary = p(tertiaryPalette, 40, 80)
    val onTertiary = p(tertiaryPalette, 100, 20)
    val tertiaryContainer = p(tertiaryPalette, 90, 30)
    val onTertiaryContainer = p(tertiaryPalette, 10, 90)
    val error = p(errorPalette, 40, 80)
    val onError = p(errorPalette, 100, 20)
    val surface = n(98, 6, 0)
    val surfaceBright = n(98, 24, 12)
    val containerLowest = n(100, 4, 0)
    val containerLow = n(96, 10, 4)
    val container = n(94, 12, 6)
    val containerHigh = n(92, 17, 10)
    val containerHighest = n(90, 22, 14)
    val onSurface = p(neutral, 10, 90)
    val onSurfaceVariant = p(neutralVariant, 30, 80)
    val outline = p(neutralVariant, 50, 60)
    val outlineVariant = p(neutralVariant, 80, 30)
    val inverseSurface = p(neutral, 20, 90)
    val inverseOnSurface = p(neutral, 95, 20)

    /** Tone of a TikTok grey ([tone]) moved onto this scheme's neutral scale: black text to onSurface, white pages to surface. */
    fun neutralTone(tone: Double): Double = when {
        !dark -> 10 + maxOf(0.0, tone - 10) * 0.98
        blackDark -> minOf(tone / 90, 1.0) * 90
        else -> 6 + minOf(tone / 90, 1.0) * 84
    }

    enum class Style { TONAL, VIBRANT, EXPRESSIVE, FIDELITY, MONOCHROME }

    companion object {
        /** The five palettes Material derives from one colour, in [style]. */
        fun palettes(seed: Int, style: Style): List<TonalPalette> {
            val s = TonalPalette.of(seed)
            val h = s.hue
            return when (style) {
                Style.TONAL -> listOf(TonalPalette(h, 48.0), TonalPalette(h, 20.0), s.shifted(60.0, 30.0), TonalPalette(h, 5.0), TonalPalette(h, 9.0))
                Style.VIBRANT -> listOf(TonalPalette(h, 100.0), s.shifted(15.0, 30.0), s.shifted(45.0, 40.0), TonalPalette(h, 10.0), TonalPalette(h, 14.0))
                Style.EXPRESSIVE -> listOf(s.shifted(-120.0, 50.0), s.shifted(-60.0, 28.0), s.shifted(60.0, 40.0), s.shifted(15.0, 9.0), s.shifted(15.0, 14.0))
                Style.FIDELITY -> listOf(TonalPalette(h, maxOf(s.chroma, 48.0)), TonalPalette(h, maxOf(s.chroma / 3, 16.0)), s.shifted(60.0, maxOf(s.chroma / 2, 30.0)), TonalPalette(h, minOf(s.chroma / 8, 8.0)), TonalPalette(h, minOf(s.chroma / 6, 12.0)))
                Style.MONOCHROME -> List(5) { TonalPalette(h, 0.0) }
            }
        }
    }
}
