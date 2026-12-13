package app.riba.ui.page

import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.riba.core.Prefs
import app.riba.feature.region.Countries
import app.riba.feature.system.DeviceIdentity
import app.riba.feature.theme.ThemeEngine
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * The first-run page (SetupActivity), drawn in Material 3 whatever theme
 * TikTok gets: a welcome, then one step at a time (look, feed, privacy, Riba
 * account) with a progress bar and Back / Next, and on the last step the
 * button that starts TikTok. Every choice is the same setting as in the menu.
 */
class SetupPage(private val start: () -> Unit) : Page() {
    override fun title(strings: Strings) = strings.setupTitle

    private var step = 0

    private companion object {
        const val STEPS = 4
    }

    override fun build(screen: RibaScreen): View {
        val root = screen.kit.vertical()
        if (step == 0) welcome(screen, root) else {
            head(screen, root)
            when (step) {
                1 -> look(screen, root)
                2 -> feed(screen, root)
                3 -> privacy(screen, root)
                else -> account(screen, root)
            }
            nav(screen, root)
        }
        return root
    }

    private fun go(screen: RibaScreen, to: Int) {
        step = to.coerceIn(0, STEPS)
        scrollY = 0
        screen.refresh()
    }

    // --- Welcome ------------------------------------------------------------

    private fun welcome(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val logo = ImageView(screen.activity).apply {
            runCatching { screen.activity.assets.open("riba/logo.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) } }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, kit.dp(28).toFloat())
            }
        }
        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(32), kit.dp(24), kit.dp(8))
            addView(logo, LinearLayout.LayoutParams(kit.dp(104), kit.dp(104)))
            addView(kit.text(s.setupWelcome, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                textSize = 26f
                setPadding(0, kit.dp(20), 0, kit.dp(10))
            })
            addView(kit.text(s.setupText, Tux.Font.P1, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
            })
        })
        root.addView(kit.group(
            null,
            point(screen, Glyph.noAds(p.accent), s.setupPointAds),
            point(screen, Glyph.palette(p.accent), s.setupPointLook),
            point(screen, Glyph.fish(p.accent), s.setupPointLangs),
        ))
        root.addView(pill(screen, s.setupBegin, primary = true) { go(screen, 1) }, button(screen, kit.dp(28)))
        root.addView(pill(screen, s.setupSkip, primary = false, flat = true) { start() }, button(screen, kit.dp(8)))
        root.addView(kit.note(s.setupLater).apply { gravity = Gravity.CENTER }, wide(screen, 0))
    }

    private fun point(screen: RibaScreen, icon: android.graphics.drawable.Drawable, text: String) =
        screen.kit.row(text, null, null, end = null).apply {
            val kit = screen.kit
            addView(ImageView(screen.activity).apply {
                setImageDrawable(icon)
                setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8))
                background = kit.rounded(Sheet.withAlpha(screen.palette.accent, 0x24), 20)
            }, 0, LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)).apply { marginEnd = kit.dp(14) })
        }

    // --- Steps --------------------------------------------------------------

    /** Progress, "Step n of 4", the step's title and what it is about. */
    private fun head(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val bar = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            for (i in 1..STEPS) {
                addView(View(screen.activity).apply {
                    background = kit.rounded(if (i <= step) p.accent else Sheet.blend(p.card, p.text, 0.12f), 3)
                }, LinearLayout.LayoutParams(0, kit.dp(6), 1f).apply { if (i > 1) marginStart = kit.dp(6) })
            }
        }
        root.addView(bar, wide(screen, kit.dp(16)))
        val (title, hint) = when (step) {
            1 -> s.setupLookTitle to s.setupLookHint
            2 -> s.setupFeedTitle to s.setupFeedHint
            3 -> s.setupPrivacyTitle to s.setupPrivacyHint
            else -> s.setupAccountTitle to s.setupAccountHint
        }
        root.addView(kit.text(s.setupStep(step, STEPS), Tux.Font.CAPTION_SEMIBOLD, p.accent), wide(screen, kit.dp(20)))
        root.addView(kit.text(title, Tux.Font.LARGE).apply { textSize = 28f }, wide(screen, kit.dp(4)))
        root.addView(kit.text(hint, Tux.Font.P1, p.textSecondary).apply { setLineSpacing(0f, 1.15f) }, wide(screen, kit.dp(6)))
    }

    private fun look(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val m3 = ThemeEngine.schemes?.let { if (p.dark) it.second else it.first }
        val row = LinearLayout(screen.activity).apply { orientation = LinearLayout.HORIZONTAL }
        fun card(id: String, name: String, hint: String, colors: List<Int>) {
            val on = Prefs.theme == id
            row.addView(kit.vertical().apply {
                setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16))
                background = kit.ripple(GradientDrawable().apply {
                    setColor(if (on) Sheet.withAlpha(p.accent, 0x1F) else p.card)
                    cornerRadius = kit.dp(24).toFloat()
                    if (on) setStroke(kit.dp(2), p.accent)
                }, kit.rounded(0xFFFFFFFF.toInt(), 24))
                isClickable = true
                setOnClickListener {
                    if (Prefs.theme != id) {
                        Prefs.theme = id
                        screen.refresh()
                    }
                }
                addView(LinearLayout(screen.activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    colors.forEachIndexed { i, c ->
                        addView(View(screen.activity).apply { background = kit.rounded(c, 14) },
                            LinearLayout.LayoutParams(kit.dp(28), kit.dp(28)).apply { if (i > 0) marginStart = -kit.dp(8) })
                    }
                })
                addView(kit.text(name, Tux.Font.P1_SEMIBOLD).apply { setPadding(0, kit.dp(14), 0, 0) })
                addView(kit.text(hint, Tux.Font.CAPTION, p.textSecondary).apply { setPadding(0, kit.dp(2), 0, 0) })
                addView(kit.icon(if (on) Glyph.check(p.accent) else Glyph.check(0), 20),
                    LinearLayout.LayoutParams(kit.dp(20), kit.dp(20)).apply { topMargin = kit.dp(10) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                if (row.childCount > 0) marginStart = kit.dp(12)
            })
        }
        card(ThemeEngine.TIKTOK, s.themeTikTok, s.themeTikTokHint, listOf(0xFF161823.toInt(), Palette.PINK, Palette.CYAN))
        card(ThemeEngine.MATERIAL, s.themeMaterial, s.themeMaterialHint,
            m3?.let { listOf(it.primary, it.secondary, it.tertiary) } ?: listOf(p.accent, p.text, p.textSecondary))
        root.addView(row, wide(screen, kit.dp(24)))
        root.addView(kit.note(s.setupThemeNote), wide(screen, kit.dp(4)))
    }

    private fun feed(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val country = Countries.byIso(Prefs.region)
        root.addView(kit.group(
            s.sectionFeed,
            kit.toggle(s.noAds, s.noAdsHint, Glyph.noAds(p.text), Prefs.noAds) { Prefs.noAds = it },
            kit.toggle(s.maxQuality, s.maxQualityHint, Glyph.quality(p.text), Prefs.maxQuality) { Prefs.maxQuality = it },
            kit.toggle(s.seekEverywhere, s.seekEverywhereHint, Glyph.seek(p.text), Prefs.seekEverywhere) { Prefs.seekEverywhere = it },
        ))
        root.addView(kit.group(
            s.sectionRegion,
            kit.row(
                s.country, s.countryHint, Glyph.globe(p.text),
                value = country?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: s.countryOff,
            ) { screen.push(RegionPage()) },
        ))
    }

    private fun privacy(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        root.addView(kit.group(
            null,
            kit.toggle(s.ownAndroidId, s.ownAndroidIdHint, Glyph.shield(p.text), Prefs.spoofIds) { on ->
                if (on) DeviceIdentity.enable() else Prefs.spoofIds = false
            },
            note = s.setupDeviceNote,
        ))
        root.addView(kit.group(
            null,
            kit.row(s.analytics, s.telemetryMenuHint, Glyph.eye(p.text)) { screen.push(TelemetryPage()) },
        ))
    }

    private fun account(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        root.addView(kit.group(
            null,
            kit.toggle(s.ribaSignIn, s.ribaSignInHint, Glyph.person(p.text), Prefs.ribaSignIn) { Prefs.ribaSignIn = it },
            note = s.ribaSignInNote,
        ))
    }

    /** Back and Next (Start TikTok on the last step). */
    private fun nav(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val s = screen.strings
        val last = step == STEPS
        root.addView(LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(pill(screen, s.setupBack, primary = false) { go(screen, step - 1) },
                LinearLayout.LayoutParams(0, kit.dp(52), 1f).apply { marginEnd = kit.dp(10) })
            addView(pill(screen, if (last) s.setupStart else s.setupNext, primary = true) { if (last) start() else go(screen, step + 1) },
                LinearLayout.LayoutParams(0, kit.dp(52), if (last) 1.6f else 1f))
        }, wide(screen, kit.dp(28)))
        root.addView(View(screen.activity), LinearLayout.LayoutParams(1, kit.dp(24)))
    }

    // --- Parts --------------------------------------------------------------

    private fun pill(screen: RibaScreen, label: String, primary: Boolean, flat: Boolean = false, onClick: () -> Unit): TextView {
        val kit = screen.kit
        val p = screen.palette
        val fill = when {
            primary -> p.accent
            flat -> 0
            else -> Sheet.blend(p.card, p.accent, 0.18f)
        }
        return kit.text(label, Tux.Font.P1_SEMIBOLD, if (primary) p.onAccent else if (flat) p.accent else p.text).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(kit.dp(16), 0, kit.dp(16), 0)
            background = kit.ripple(kit.rounded(fill, 26), kit.rounded(0xFFFFFFFF.toInt(), 26))
            isClickable = true
            setOnClickListener { onClick() }
        }
    }

    private fun wide(screen: RibaScreen, top: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            val side = screen.palette.inset
            setMargins(side, top, side, 0)
        }

    private fun button(screen: RibaScreen, top: Int) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, screen.kit.dp(52)).apply {
            val side = screen.palette.inset
            setMargins(side, top, side, 0)
        }
}
