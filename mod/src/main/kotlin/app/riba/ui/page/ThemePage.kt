package app.riba.ui.page

import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.riba.core.Prefs
import app.riba.feature.text.TypingAnim
import app.riba.feature.theme.ThemeEngine
import app.riba.feature.ui.CustomFont
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.ThemePreview
import app.riba.ui.Tux

/**
 * Customization and themes: the theme (TikTok's own look or Material 3), its
 * colours, the font and the typing animation. Theme choices are saved at
 * once and take effect after a restart, which the button at the bottom does.
 */
class ThemePage : Page() {
    override fun title(strings: Strings) = strings.customize


    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val theme = Prefs.theme
        val user = Prefs.themeColors(theme)

        // The two themes, side by side, each as a small screen in its colours.
        val cards = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(12))
        }
        for ((id, label) in listOf(ThemeEngine.TIKTOK to s.themeTikTok, ThemeEngine.MATERIAL to s.themeMaterial)) {
            val preview = ThemePreview(screen.activity).apply {
                look = ThemeEngine.look(screen.activity, id, Prefs.themeColors(id), p.dark)
                chosen = id == theme
                outline = p.accent
            }
            val column = kit.vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                isClickable = true
                setOnClickListener {
                    if (Prefs.theme != id) {
                        Prefs.theme = id
                        screen.refresh()
                    }
                }
                addView(preview, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
                addView(kit.text(label, Tux.Font.P1_SEMIBOLD, if (id == theme) p.text else p.textSecondary).apply {
                    gravity = Gravity.CENTER
                    setPadding(0, kit.dp(8), 0, 0)
                })
            }
            cards.addView(column, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (id == ThemeEngine.TIKTOK) marginEnd = kit.dp(12)
            })
        }
        root.addView(kit.group(s.themeSection, cards, note = if (theme == ThemeEngine.MATERIAL) s.themeMaterialHint else s.themeTikTokHint))

        fun swatch(rgb: Int?): GradientDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(kit.dp(22), kit.dp(22))
            if (rgb != null) setColor(rgb or (0xFF shl 24)) else {
                setColor(0)
                setStroke(kit.dp(2), p.textSecondary)
            }
        }
        fun colour(title: String, hint: String?, role: String, unset: Int, unsetLabel: String? = null) =
            kit.row(title, hint, value = if (user[role] == null) unsetLabel ?: s.colourDefault else null, end = swatch(user[role] ?: unset.takeIf { unsetLabel == null })) {
                screen.push(ColorPage(title, theme, role, unset, unsetLabel))
            }

        if (theme == ThemeEngine.MATERIAL) {
            val rows = mutableListOf<View>()
            if (Build.VERSION.SDK_INT >= 31) {
                rows += kit.toggle(s.colourWallpaper, s.colourWallpaperHint, Glyph.palette(p.text), Prefs.m3Wallpaper) {
                    Prefs.m3Wallpaper = it
                    screen.refresh()
                }
            }
            if (!Prefs.m3Wallpaper || Build.VERSION.SDK_INT < 31) {
                rows += colour(s.colourSeed, s.colourSeedHint, "seed", ThemeEngine.DEFAULT_SEED)
                rows += kit.row(s.colourStyle, value = s.paletteStyle(Prefs.m3Style)) {
                    Sheet.show(screen.activity, s.colourStyle, STYLES.map { style ->
                        Sheet.Option(s.paletteStyle(style), null, { c -> if (style == Prefs.m3Style) Glyph.check(c) else Glyph.palette(c) }) {
                            Prefs.m3Style = style
                            screen.refresh()
                        }
                    })
                }
            }
            rows += kit.toggle(s.colourBlack, s.colourBlackHint, Glyph.moon(p.text), Prefs.m3Black) {
                Prefs.m3Black = it
                screen.refresh()
            }
            rows += kit.toggle(s.m3Font, s.m3FontHint, Glyph.text(p.text), Prefs.m3Font) {
                Prefs.m3Font = it
                screen.refresh()
            }
            rows += kit.toggle(s.m3Floating, s.m3FloatingHint, Glyph.dock(p.text), Prefs.m3Floating) {
                Prefs.m3Floating = it
                screen.refresh()
            }
            root.addView(kit.group(s.themeColours, *rows.toTypedArray()))
            root.addView(schemeStrip(screen, user))
            root.addView(
                kit.group(
                    s.keyColours,
                    colour(s.colourPrimary, null, "primary", 0, s.colourAuto),
                    colour(s.colourSecondary, null, "secondary", 0, s.colourAuto),
                    colour(s.colourTertiary, null, "tertiary", 0, s.colourAuto),
                    colour(s.colourNeutral, null, "neutral", 0, s.colourAuto),
                    note = s.keyColoursNote,
                ),
            )
        } else {
            val rows = mutableListOf(
                colour(s.colourAccent, s.colourAccentHint, "accent", ThemeEngine.TIKTOK_RED),
                colour(s.colourAccent2, s.colourAccent2Hint, "accent2", ThemeEngine.TIKTOK_CYAN),
                colour(s.colourTint, s.colourTintHint, "tint", 0, s.colourAuto),
            )
            if (user.isNotEmpty()) rows += kit.row(s.colourReset, end = null) {
                Prefs.setThemeColors(theme, emptyMap())
                screen.refresh()
            }
            root.addView(kit.group(s.themeColours, *rows.toTypedArray()))
        }

        root.addView(
            kit.group(
                s.themeLook,
                kit.row(s.font, s.fontHint, Glyph.text(p.text), value = when (Prefs.font) {
                    CustomFont.SYSTEM -> s.fontSystem
                    CustomFont.FILE -> Prefs.fontFileName.ifBlank { s.fontFile }
                    CustomFont.FAMILY -> Prefs.fontName
                    else -> s.fontTikTok
                }) { screen.push(FontPage()) },
                kit.row(s.typing, s.typingHint, Glyph.text(p.text), value = when (val id = Prefs.typingAnim) {
                    TypingAnim.OFF -> s.typingOff
                    TypingAnim.CUSTOM -> s.typingCustom
                    else -> s.typingStyle(id)
                }) { screen.push(TypingPage()) },
                note = if (Build.VERSION.SDK_INT < 30) s.themeOldAndroid else s.themeNote,
            ),
        )
        if (ThemeEngine.stateKey() != ThemeEngine.startedWith) {
            root.addView(kit.button(s.themeApply) { RibaScreen.restartTikTok(screen.activity) }, kit.fullWidth(top = kit.dp(16)))
        }
        return root
    }

    /** The Material roles of the chosen colours, light and dark, as a strip of colour chips. */
    private fun schemeStrip(screen: RibaScreen, user: Map<String, Int>): View {
        val kit = screen.kit
        val (light, dark) = ThemeEngine.materialSchemes(screen.activity, user)
        val box = kit.vertical().apply { setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(4)) }
        for ((label, sc) in listOf(screen.strings.themeLight to light, screen.strings.themeDark to dark)) {
            val line = LinearLayout(screen.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, kit.dp(4), 0, kit.dp(4))
            }
            line.addView(kit.text(label, Tux.Font.CAPTION, screen.palette.textSecondary), LinearLayout.LayoutParams(kit.dp(64), LinearLayout.LayoutParams.WRAP_CONTENT))
            for (c in intArrayOf(sc.primary, sc.primaryContainer, sc.secondaryContainer, sc.tertiary, sc.tertiaryContainer, sc.surface, sc.container, sc.onSurface)) {
                line.addView(View(screen.activity).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = kit.dp(6).toFloat()
                        setColor(c)
                        setStroke(1, screen.palette.divider)
                    }
                }, LinearLayout.LayoutParams(0, kit.dp(28), 1f).apply { marginEnd = kit.dp(4) })
            }
            box.addView(line)
        }
        return box
    }

    private companion object {
        val STYLES = listOf("tonal", "vibrant", "expressive", "fidelity", "monochrome")
    }
}
