package app.riba.ui.page

import android.view.View
import app.riba.core.Prefs
import app.riba.feature.profile.OwnProfile
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** Other people's profiles: how many video columns, and whether their counts show. */
class ProfileLookPage : Page() {
    override fun title(strings: Strings) = strings.profileLook

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        root.addView(kit.group(
            null,
            kit.toggle(s.exactCounts, s.exactCountsHint, Glyph.chart(p.text), Prefs.exactCounts) {
                Prefs.exactCounts = it
                OwnProfile.reload()
            },
            kit.toggle(s.hideCounts, s.hideCountsHint, Glyph.person(p.text), Prefs.hideCounts) {
                Prefs.hideCounts = it
                OwnProfile.reload()
            },
        ))
        root.addView(kit.text(s.profileColumns, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(8))
        })
        root.addView(kit.segments(listOf(2 to "2", 3 to "3", 4 to "4"), Prefs.profileColumns) {
            Prefs.profileColumns = it
            screen.refresh()
        }, kit.fullWidth())
        root.addView(kit.note(s.profileNote))
        return root
    }
}
