package app.riba.ui.page

import android.view.View
import app.riba.core.Prefs
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** Seeking with two taps at the edges of a video: on or off, and how far. */
class EdgeSeekPage : Page() {
    override fun title(strings: Strings) = strings.edgeSeek

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        root.addView(kit.group(
            null,
            kit.toggle(s.edgeSeekOn, s.edgeSeekHint, Glyph.seek(p.text), Prefs.edgeSeek) { Prefs.edgeSeek = it },
            note = s.edgeSeekNote,
        ))
        root.addView(kit.text(s.edgeSeekStep, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8))
        })
        root.addView(kit.segments(STEPS.map { it to s.seconds(it) }, Prefs.edgeSeekSeconds) {
            Prefs.edgeSeekSeconds = it
            screen.refresh()
        }, kit.fullWidth())
        return root
    }

    private companion object {
        val STEPS = listOf(5, 10, 15, 30)
    }
}
