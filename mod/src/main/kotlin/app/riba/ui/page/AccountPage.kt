package app.riba.ui.page

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.view.View
import android.widget.ImageView
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Reflect
import app.riba.feature.lang.LangEngine
import app.riba.feature.server.News
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.RibaAccount
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings

/**
 * "Riba account", opened from the menu of your own profile: how the Riba server
 * sees this TikTok account (connection, and the SCAM mark and the admin role
 * for those who have them), the badge shown next to your name, and the badges you own. The
 * account is asked for again when the page opens, so a badge given a minute ago
 * is already here. Supporting the mod (SupporterPage) and promo codes
 * (PromoPage) are pages of their own.
 */
class AccountPage : Page() {
    override fun title(strings: Strings) = strings.ribaAccount

    private var asked = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        if (!asked) {
            asked = true
            RibaAccount.reload(Riba.env) { if (screen.isShowing) screen.refresh() }
        }

        val account = RibaAccount.account
        val user = Account.user(Riba.env)
        val uid = Account.uid(Riba.env)
        val handle = (Reflect.call(user, "getUniqueId") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val scam = RibaAccount.scam()
        root.addView(kit.group(
            s.accountStatus,
            *listOfNotNull(
                uid?.let {
                    kit.row(handle?.let { h -> "@$h" } ?: s.accountTikTok, "UID $it", Glyph.person(p.text), end = Glyph.document(p.textSecondary)) {
                        copy(screen, it)
                    }
                },
                kit.row(s.accountServer, null, Glyph.globe(p.text), value = if (account != null) s.accountConnected else s.accountOffline, end = null),
                // The role only for admins: everyone else is a user, which says nothing.
                if (account != null && RibaAccount.permissions().isNotEmpty()) {
                    kit.row(s.accountRole, null, Glyph.shield(p.text), value = s.roleAdmin, end = null)
                } else null,
                // The SCAM mark only when there is one, as with the role: "none" says nothing either.
                if (account != null && scam != null) {
                    kit.row(s.accountScam, null, Glyph.warning(Palette.PINK), value = s.scamYes) { ProfileBadge.openScam(screen.activity, scam) }
                } else null,
            ).toTypedArray(),
        ))

        val owned = RibaAccount.ownedBadges()
        if (owned.isNotEmpty()) {
            val shown = RibaAccount.shownBadge()
            root.addView(kit.group(
                null,
                kit.row(s.myBadge, s.myBadgeHint, Glyph.check(p.text), value = owned.firstOrNull { it.id == shown }?.name ?: s.badgeNone) {
                    screen.push(BadgePage())
                },
            ))
        }

        root.addView(kit.group(
            null,
            kit.row(s.notifications, s.notificationsHint, Glyph.bubble(p.text), value = News.unread.takeIf { it > 0 }?.toString()) { screen.push(NotificationsPage()) },
            kit.row(s.langs, s.langsHint, Glyph.text(p.text), value = LangEngine.active?.name) { screen.push(LanguagesPage()) },
            kit.row(s.supportDev, s.supportDevHint, Glyph.heart(p.text)) { screen.push(SupporterPage(null)) },
            kit.row(s.promoActivate, s.promoActivateHint, Glyph.ticket(p.text)) { screen.push(PromoPage()) },
        ))

        val items = owned.map { badge ->
            kit.row(badge.name, badge.description.ifBlank { null }, ProfileBadge.fallback(badge, kit.dp(24))) {
                ProfileBadge.openBadge(screen.activity, badge)
            }.also { row ->
                val icon = row.getChildAt(0) as? ImageView
                ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
                    if (bitmap != null) icon?.setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
                }
            }
        }.ifEmpty { listOf(kit.row(s.inventoryEmpty, end = null)) }
        root.addView(kit.group(s.inventory, *items.toTypedArray(), note = s.inventoryNote))
        return root
    }

    private fun copy(screen: RibaScreen, text: String) {
        val clipboard = screen.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok", text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(screen.activity, screen.strings.copied, Toast.LENGTH_SHORT).show()
    }
}
