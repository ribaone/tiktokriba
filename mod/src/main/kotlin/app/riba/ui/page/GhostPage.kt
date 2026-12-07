package app.riba.ui.page

import android.view.View
import app.riba.core.Prefs
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** Ghost mode: the master switch and its parts. */
class GhostPage : Page() {
    override fun title(strings: Strings) = strings.ghost

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        root.addView(
            kit.group(
                null,
                kit.toggle(s.ghost, s.ghostHint, Glyph.ghost(p.text), Prefs.ghost) { Prefs.ghost = it },
            ),
        )
        root.addView(
            kit.group(
                s.ghostParts,
                kit.toggle(s.ghostOnline, null, null, Prefs.ghostOnline) { Prefs.ghostOnline = it },
                kit.toggle(s.ghostTyping, null, null, Prefs.ghostTyping) { Prefs.ghostTyping = it },
                kit.toggle(s.ghostRead, s.ghostReadHint, null, Prefs.ghostRead) { Prefs.ghostRead = it },
                kit.toggle(s.ghostProfile, s.ghostProfileHint, null, Prefs.ghostProfile) { Prefs.ghostProfile = it },
                kit.toggle(s.ghostStory, s.ghostStoryHint, null, Prefs.ghostStory) { Prefs.ghostStory = it },
                kit.toggle(s.ghostLive, s.ghostLiveHint, null, Prefs.ghostLive) { Prefs.ghostLive = it },
                note = s.ghostNote,
            ),
        )
        return root
    }
}
