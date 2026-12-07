package app.riba.ui.page

import android.graphics.BitmapFactory
import android.graphics.Outline
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.core.Prefs
import app.riba.feature.region.Countries
import app.riba.feature.system.DeviceIdentity
import app.riba.feature.theme.ThemeEngine
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * The first-run page (SetupActivity): the few settings worth choosing before
 * TikTok first starts, each one the same as in the mod's menu, and a button
 * that starts TikTok. Everything else waits for the menu.
 */
class SetupPage(private val start: () -> Unit) : Page() {
    override fun title(strings: Strings) = strings.setupTitle

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        root.addView(hero(screen))

        val country = Countries.byIso(Prefs.region)
        root.addView(kit.group(
            s.sectionRegion,
            kit.row(
                s.country, s.countryHint, Glyph.globe(p.text),
                value = country?.let { "${it.flag} ${it.displayName(s.locale)}" } ?: s.countryOff,
            ) { screen.push(RegionPage()) },
        ))

        root.addView(kit.group(
            s.sectionFeed,
            kit.toggle(s.noAds, s.noAdsHint, Glyph.noAds(p.text), Prefs.noAds) { Prefs.noAds = it },
            kit.toggle(s.maxQuality, s.maxQualityHint, Glyph.quality(p.text), Prefs.maxQuality) { Prefs.maxQuality = it },
            kit.toggle(s.seekEverywhere, s.seekEverywhereHint, Glyph.seek(p.text), Prefs.seekEverywhere) { Prefs.seekEverywhere = it },
        ))

        fun theme(id: String, title: String, hint: String) =
            kit.row(title, hint, Glyph.palette(p.text), end = if (Prefs.theme == id) Glyph.check(p.accent) else null) {
                if (Prefs.theme != id) {
                    Prefs.theme = id
                    screen.refresh()
                }
            }
        root.addView(kit.group(
            s.themeSection,
            theme(ThemeEngine.TIKTOK, s.themeTikTok, s.themeTikTokHint),
            theme(ThemeEngine.MATERIAL, s.themeMaterial, s.themeMaterialHint),
            note = s.setupThemeNote,
        ))

        root.addView(kit.group(
            s.sectionPrivacy,
            kit.toggle(s.ownAndroidId, s.ownAndroidIdHint, Glyph.shield(p.text), Prefs.spoofIds) { on ->
                if (on) DeviceIdentity.enable() else Prefs.spoofIds = false
            },
            kit.row(s.analytics, s.telemetryMenuHint, Glyph.shield(p.text)) { screen.push(TelemetryPage()) },
            note = s.setupDeviceNote,
        ))

        root.addView(kit.group(
            s.ribaAccount,
            kit.toggle(s.ribaSignIn, s.ribaSignInHint, Glyph.person(p.text), Prefs.ribaSignIn) { Prefs.ribaSignIn = it },
            note = s.ribaSignInNote,
        ))

        root.addView(kit.button(s.setupStart) { start() }, kit.fullWidth(top = kit.dp(24)))
        root.addView(kit.note(s.setupLater).apply { gravity = Gravity.CENTER }, kit.fullWidth())
        return root
    }

    private fun hero(screen: RibaScreen): View {
        val kit = screen.kit
        val logo = ImageView(screen.activity).apply {
            runCatching { screen.activity.assets.open("riba/logo.png").use { setImageBitmap(BitmapFactory.decodeStream(it)) } }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) =
                    outline.setRoundRect(0, 0, view.width, view.height, kit.dp(22).toFloat())
            }
        }
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(20), kit.dp(24), kit.dp(4))
            addView(logo, LinearLayout.LayoutParams(kit.dp(88), kit.dp(88)))
            addView(kit.text(screen.strings.setupWelcome, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(16), 0, kit.dp(8))
            })
            addView(kit.text(screen.strings.setupText, Tux.Font.P1, screen.palette.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
            })
        }
    }
}
