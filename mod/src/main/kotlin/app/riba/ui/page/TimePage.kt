package app.riba.ui.page

import android.view.View
import app.riba.core.Prefs
import app.riba.feature.text.TimeStyle
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** How times are shown: the formats, each with how it looks. */
class TimePage : Page() {
    override fun title(strings: Strings) = strings.timeDisplay

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val now = System.currentTimeMillis()
        val yesterday = now - 26L * 3600 * 1000
        val longAgo = now - 2L * 365 * 24 * 3600 * 1000
        val current = TimeStyle.current()
        val labels = mapOf(
            TimeStyle.TIKTOK to s.timeTikTok,
            TimeStyle.EXACT to s.timeExact,
            TimeStyle.DATE to s.timeDate,
            TimeStyle.NUMERIC to s.timeNumeric,
            TimeStyle.BOTH to s.timeBoth,
        )
        val rows = TimeStyle.entries.map { style ->
            val sample = style.format(yesterday, s.sampleAgo) + "  ·  " + style.format(longAgo, s.sampleOld)
            kit.row(labels.getValue(style), sample, end = if (style == current) Glyph.check(p.accent) else null) {
                Prefs.timeStyle = style.key
                screen.refresh()
            }
        }
        root.addView(kit.group(s.timeStyleTitle, *rows.toTypedArray(), note = s.timeNote))
        return root
    }
}
