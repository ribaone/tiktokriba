package app.riba.ui.page

import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.riba.feature.server.RibaAccount
import app.riba.feature.server.RibaFish
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Fish (рибки): the balance, a frozen balance's reason, how they are earned
 * (the numbers come from the server) and the last changes; the market is one
 * tap away.
 */
class FishPage : Page() {
    override fun title(strings: Strings) = strings.fish

    private var state = RibaFish.last
    private var asked = false
    private var failed = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        if (RibaAccount.token() == null) {
            root.addView(kit.group(null, kit.row(s.signInFirst, end = null)))
            return root
        }
        if (!asked) {
            asked = true
            RibaFish.load { got ->
                if (got != null) state = got else failed = true
                if (screen.isTop(this)) screen.refresh()
            }
        }
        val st = state
        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(20), kit.dp(24), kit.dp(8))
            addView(kit.icon(Glyph.fish(if (st?.frozen != null) p.textSecondary else p.accent), 56), LinearLayout.LayoutParams(kit.dp(56), kit.dp(56)))
            addView(kit.text(st?.balance?.toString() ?: "…", Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                textSize = 34f
                setPadding(0, kit.dp(8), 0, 0)
            })
            addView(kit.text(when {
                st == null && failed -> s.fishOffline
                st?.rules != null -> s.fishToday(st.earnedToday, st.rules.perDay)
                else -> s.fishBalance
            }, Tux.Font.P1, p.textSecondary).apply { gravity = Gravity.CENTER })
        })

        st?.frozen?.let { frozen ->
            root.addView(kit.group(
                null,
                kit.row(s.fishFrozen, frozen.reason, Glyph.lock(Palette.PINK), end = null),
                note = s.fishFrozenNote,
            ))
        }

        root.addView(kit.button(s.market) { screen.push(MarketPage()) }.apply {
            layoutParams = kit.fullWidth(top = kit.dp(8))
        })

        st?.rules?.let { r ->
            root.addView(kit.group(
                s.fishHow,
                kit.row(s.fishDaily, null, Glyph.clock(p.text), value = "+${r.daily}", end = null),
                kit.row(s.fishLike, s.fishLikeHint(r.likerAgeDays), Glyph.heart(p.text), value = "+${r.like}", end = null),
                kit.row(s.fishLanguage, s.fishLanguageHint(r.languageMinStrings), Glyph.text(p.text), value = "+${r.language}", end = null) {
                    screen.push(LanguagesPage())
                },
                note = s.fishPerDay(r.perDay),
            ))
        }

        if (st != null) {
            val rows = st.history.map { e ->
                kit.row(s.fishReason(e.reason), listOfNotNull(e.note, day(e.at)).joinToString(" · "), null,
                    value = (if (e.amount > 0) "+" else "") + e.amount, end = null)
            }.ifEmpty { listOf(kit.row(s.fishHistoryEmpty, end = null)) }
            root.addView(kit.group(s.fishHistory, *rows.toTypedArray()))
        }
        return root
    }

    private fun day(iso: String) = runCatching {
        val at = java.time.Instant.parse(iso)
        java.time.format.DateTimeFormatter.ofPattern("d MMM, HH:mm").withZone(java.time.ZoneId.systemDefault()).format(at)
    }.getOrDefault(iso.take(10))
}
