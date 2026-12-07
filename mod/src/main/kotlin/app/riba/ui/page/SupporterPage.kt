package app.riba.ui.page

import android.content.Intent
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.riba.core.Diary
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.Profiles
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Supporting the mod: from a supporter badge's sheet ([badge], as the sheet
 * showed it), what the badge is and where to pay for it; from Riba account
 * ([badge] null), a word about the mod and the same ways to pay. The ways to pay come from the
 * server (GET /v1/donate), so the owners change links without a mod update;
 * a way the server leaves empty is not shown. The badge itself comes as a
 * promo code, so the page also leads to entering one.
 */
class SupporterPage(private val badge: Profiles.Badge?) : Page() {
    override fun title(strings: Strings) = if (badge == null) strings.supportDev else strings.badgeGet

    /** Kept across rebuilds: the links (the last ones the server gave until it answers again) and whether it failed. */
    private var links = RibaAccount.donate
    private var loading = false
    private var failed = false
    private var asked = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()

        val size = kit.dp(72)
        val icon = ImageView(screen.activity).apply {
            if (badge != null) {
                setImageDrawable(ProfileBadge.fallback(badge, size))
                contentDescription = badge.name
                ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
                    if (bitmap != null) setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
                }
            } else {
                setImageDrawable(Glyph.heart(p.accent))
            }
        }
        root.addView(kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(24), kit.dp(20), kit.dp(24), kit.dp(4))
            addView(icon, LinearLayout.LayoutParams(size, size))
            addView(kit.text(badge?.name ?: s.supportDev, Tux.Font.LARGE).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(12), 0, 0)
            })
            addView(kit.text(if (badge == null) s.supportText else badge.description.ifBlank { s.supporterText }, Tux.Font.P1, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.15f)
                setPadding(0, kit.dp(8), 0, 0)
            })
        })

        // From the account page the ways to pay are always shown: supporting again is fine.
        val owned = badge?.takeIf { b -> RibaAccount.ownedBadges().any { it.id == b.id } }
        if (owned != null) {
            root.addView(kit.group(null, kit.row(s.supporterOwned, icon = ProfileBadge.fallback(owned, kit.dp(24)), end = null)))
        } else {
            root.addView(buying(screen))
        }
        return root
    }

    private fun buying(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        if (!asked) load(screen)
        val box = kit.vertical()
        val current = links
        if (current == null) {
            box.addView(kit.note(if (failed) s.donateOffline else s.donateLoading).apply { gravity = Gravity.CENTER }, kit.fullWidth(top = kit.dp(16)))
            if (failed) box.addView(kit.button(s.donateRetry, primary = false) { load(screen) }, kit.fullWidth(top = kit.dp(12)))
        } else {
            fun open(url: String) = runCatching {
                screen.activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure { Diary.w("supporter", "could not open $url", it) }
            fun hint(url: String) = if (Uri.parse(url).host.orEmpty().let { it == "t.me" || it.endsWith(".t.me") }) s.donateTelegram else Uri.parse(url).host
            val rows = listOfNotNull(
                current.funpay?.let { url -> kit.row(s.donateFunpay, s.donateFunpayHint, Glyph.bag(p.text)) { open(url) } },
                current.crypto?.let { url -> kit.row(s.donateCrypto, hint(url), Glyph.coin(p.text)) { open(url) } },
                current.other?.let { url -> kit.row(s.donateOther, hint(url), Glyph.bubble(p.text)) { open(url) } }
            )
            if (rows.isEmpty()) box.addView(kit.note(s.donateNone).apply { gravity = Gravity.CENTER }, kit.fullWidth(top = kit.dp(16)))
            else box.addView(kit.group(null, *rows.toTypedArray(), note = s.donateNote))
        }
        box.addView(kit.group(null, kit.row(s.donateHaveCode, icon = Glyph.ticket(p.text)) { screen.push(PromoPage()) }))
        return box
    }

    /** Asks the server for the links; the page is rebuilt with the answer. */
    private fun load(screen: RibaScreen) {
        if (loading) return
        asked = true
        loading = true
        failed = false
        RibaAccount.loadDonate { answer ->
            loading = false
            if (answer != null) links = answer else failed = links == null
            if (screen.isShowing) screen.refresh()
        }
    }
}
