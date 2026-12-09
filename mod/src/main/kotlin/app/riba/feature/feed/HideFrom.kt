package app.riba.feature.feed

import android.widget.Toast
import app.riba.core.Env
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.Feature
import app.riba.feature.details.SharePanel
import app.riba.ui.Glyph
import app.riba.ui.Sheet
import app.riba.ui.Strings

/** "Filter" in the share panel: no more posts by this author, or with this sound (FeedFilter hides them). */
object HideFrom : Feature {
    override val id = "hidefrom"

    override fun wants(env: Env) = env.isMainProcess

    override fun install(env: Env): Boolean {
        SharePanel.add(SharePanel.Action("riba_filter", { it.filterPost }, { Glyph.filter(it) }, "icon_filter") { activity, aweme ->
            val s = Strings.of(activity.resources)
            fun done() = Toast.makeText(activity, s.filterAdded, Toast.LENGTH_SHORT).show()
            val author = FeedFilter.author(aweme)
            val sound = FeedFilter.soundId(aweme)
            val title = (Reflect.call(Reflect.call(aweme, "getMusic"), "getMusicName") as? String)?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            val options = listOfNotNull(
                author?.let { name ->
                    Sheet.Option(s.hideAuthor, "@$name", { Glyph.person(it) }) {
                        Prefs.hiddenAuthors = (Prefs.hiddenAuthors + name).distinct()
                        done()
                    }
                },
                sound?.let { id ->
                    Sheet.Option(s.hideSound, title.ifEmpty { id }, { Glyph.note(it) }) {
                        Prefs.hiddenSounds = Prefs.hiddenSounds.filterNot { it.startsWith("$id ") } + "$id ${title.ifEmpty { id }}"
                        done()
                    }
                },
            )
            Sheet.show(activity, s.filterPost, options)
        })
        return true
    }
}
