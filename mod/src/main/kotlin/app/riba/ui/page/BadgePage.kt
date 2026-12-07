package app.riba.ui.page

import android.graphics.drawable.BitmapDrawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/** The badges this account owns: which one to show next to the name, or none. */
class BadgePage : Page() {
    override fun title(strings: Strings) = strings.myBadge

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val owned = RibaAccount.ownedBadges()
        val shown = RibaAccount.shownBadge()

        fun pick(id: String?) {
            if (id == shown) return
            RibaAccount.chooseBadge(id) { ok ->
                if (ok) screen.refresh()
                else Toast.makeText(screen.activity, s.badgeNotSaved, Toast.LENGTH_SHORT).show()
            }
        }

        fun mark(on: Boolean) = if (on) Glyph.check(p.accent) else null

        val rows = owned.map { badge ->
            val size = kit.dp(24)
            kit.row(badge.name, badge.description.ifBlank { null }, ProfileBadge.fallback(badge, size), end = mark(badge.id == shown)) { pick(badge.id) }
                .also { row ->
                    // The picture replaces the coloured disc when it loads.
                    val icon = row.getChildAt(0) as? ImageView
                    ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
                        if (bitmap != null) icon?.setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
                    }
                }
        }
        val none = kit.row(s.badgeNone, s.badgeNoneHint, null, end = mark(shown == null)) { pick(null) }
        root.addView(kit.group(s.badgesOwned, *rows.toTypedArray(), none, note = s.badgesNote))
        return root.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
    }
}
