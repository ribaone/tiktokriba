package app.riba.ui.page

import android.graphics.Typeface
import android.view.View
import android.widget.Toast
import app.riba.core.Prefs
import app.riba.feature.ui.CustomFont
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.io.File

/** The font for TikTok's text: TikTok's, the phone's default, any family the phone has, or a file; each shown in itself. */
class FontPage : Page() {
    override fun title(strings: Strings) = strings.font

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val current = Prefs.font
        val activity = screen.activity

        fun pickRestart(value: String) {
            if (value == Prefs.font) return
            Prefs.font = value
            screen.refresh()
            screen.offerRestart()
        }
        fun sample(face: Typeface?) = kit.text(s.fontSample, Tux.Font.BODY, p.textSecondary).apply {
            face?.let { typeface = it }
            setPadding(kit.dp(16), 0, kit.dp(16), kit.dp(12))
        }
        val fileFace = CustomFont.file(activity).takeIf { it.exists() }?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }

        val rows = mutableListOf<View>()
        rows += kit.row(s.fontTikTok, end = if (current == CustomFont.TIKTOK) Glyph.check(p.accent) else null) { pickRestart(CustomFont.TIKTOK) }
        rows += sample(tiktokFace(activity))
        rows += kit.row(s.fontSystem, end = if (current == CustomFont.SYSTEM) Glyph.check(p.accent) else null) { pickRestart(CustomFont.SYSTEM) }
        rows += sample(Typeface.DEFAULT)
        root.addView(kit.group(null, *rows.toTypedArray()))
        rows.clear()

        // Every font family the phone has, each shown in itself.
        for (family in CustomFont.installed().filter { it != "sans-serif" }) {
            val on = current == CustomFont.FAMILY && Prefs.fontName == family
            rows += kit.row(family, end = if (on) Glyph.check(p.accent) else null) {
                if (on) return@row
                Prefs.fontName = family
                Prefs.font = CustomFont.FAMILY
                screen.refresh()
                screen.offerRestart()
            }
            rows += sample(Typeface.create(family, Typeface.NORMAL))
        }
        if (rows.isNotEmpty()) root.addView(kit.group(s.fontInstalled, *rows.toTypedArray()))
        rows.clear()

        if (fileFace != null) {
            rows += kit.row(s.fontFile, Prefs.fontFileName.ifBlank { null }, end = if (current == CustomFont.FILE) Glyph.check(p.accent) else null) { pickRestart(CustomFont.FILE) }
            rows += sample(fileFace)
        }
        rows += kit.row(s.fontPick, icon = Glyph.download(p.text), end = null) {
            CustomFont.pick(activity) { ok ->
                activity.runOnUiThread {
                    if (ok) {
                        screen.refresh()
                        screen.offerRestart()
                    } else {
                        Toast.makeText(activity, s.fontBad, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        root.addView(kit.group(s.fontFileSection, *rows.toTypedArray(), note = s.fontNote))
        return root
    }

    /** TikTok's own text font, read from its assets through a file (asset loads may be the mod's). */
    private fun tiktokFace(activity: android.app.Activity): Typeface? = runCatching {
        val cached = File(activity.cacheDir, "riba_tiktok_font.otf")
        if (!cached.exists()) activity.assets.open("font/TikTok-Text-Regular.otf").use { input -> cached.outputStream().use { input.copyTo(it) } }
        Typeface.createFromFile(cached)
    }.getOrNull()
}
