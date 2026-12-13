package app.riba.ui.page

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ImageView
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.core.Account
import app.riba.core.Reflect
import app.riba.feature.lang.LangEngine
import app.riba.feature.server.News
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.RibaAccount
import app.riba.feature.server.RibaFish
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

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
            RibaAccount.reload(Riba.env) { if (screen.isTop(this)) screen.refresh() }
            RibaFish.load { if (screen.isTop(this)) screen.refresh() }
        }

        val account = RibaAccount.account
        root.addView(header(screen), kit.fullWidth(top = kit.dp(12)))

        if (account == null) {
            root.addView(kit.group(null, kit.row(s.accountSignedOut, s.accountSignedOutHint, Glyph.globe(p.text), end = null)))
        } else {
            root.addView(fishCard(screen), kit.fullWidth(top = kit.dp(12)))

            val owned = RibaAccount.ownedBadges()
            val shown = RibaAccount.shownBadge()
            root.addView(kit.group(
                s.myStyle,
                *listOfNotNull(
                    if (owned.isNotEmpty()) kit.row(s.myBadge, s.myBadgeHint, Glyph.check(p.text), value = owned.firstOrNull { it.id == shown }?.name ?: s.badgeNone) {
                        screen.push(BadgePage())
                    } else null,
                    kit.row(s.myFrame, s.myFrameHint, Glyph.person(p.text), value = RibaAccount.shownFrame()?.name ?: s.frameNone) {
                        screen.push(BadgePage(BadgePage.FRAMES))
                    },
                    kit.row(s.nameStyle, s.nameStyleHint, Glyph.palette(p.text), value = if (RibaAccount.nameStyle() != null) s.nameStyleOn else s.nameStyleOff) {
                        screen.push(NameStylePage())
                    },
                ).toTypedArray(),
            ))
            root.addView(inventory(screen))
        }

        root.addView(kit.group(
            s.more,
            kit.row(s.notifications, s.notificationsHint, Glyph.bubble(p.text), value = News.unread.takeIf { it > 0 }?.toString()) { screen.push(NotificationsPage()) },
            kit.row(s.langs, s.langsHint, Glyph.text(p.text), value = LangEngine.active?.name) { screen.push(LanguagesPage()) },
            kit.row(s.promoActivate, s.promoActivateHint, Glyph.ticket(p.text)) { screen.push(PromoPage()) },
            kit.row(s.supportDev, s.supportDevHint, Glyph.heart(p.text)) { screen.push(SupporterPage(null)) },
        ))

        // Others' looks: shown or not, moving or still. Works signed in or not.
        root.addView(kit.group(
            s.othersLooks,
            kit.toggle(s.othersStyles, s.othersStylesHint, Glyph.eye(p.text), Prefs.othersStyles) {
                Prefs.othersStyles = it
                ProfileBadge.restyle()
            },
            kit.toggle(s.styleMotion, s.styleMotionHint, Glyph.bolt(p.text), Prefs.styleMotion) {
                Prefs.styleMotion = it
                ProfileBadge.restyle()
            },
        ))
        root.addView(View(screen.activity), LinearLayout.LayoutParams(1, kit.dp(24)))
        return root
    }

    /** Who you are: avatar, name, @username and UID (tap copies it), and chips for the server, the admin role and a SCAM mark. */
    private fun header(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val user = Account.user(Riba.env)
        val uid = Account.uid(Riba.env)
        val handle = (Reflect.call(user, "getUniqueId") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val name = (Reflect.call(user, "getNickname") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val account = RibaAccount.account
        val scam = RibaAccount.scam()
        val size = kit.dp(64)
        val avatar = ImageView(screen.activity).apply {
            setImageDrawable(Glyph.person(p.textSecondary))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = kit.rounded(Sheet.blend(p.card, p.text, 0.08f), 32)
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        runCatching {
            val model = Reflect.call(user, "getAvatarThumb") ?: Reflect.call(user, "getAvatarMedium")
            (Reflect.call(model!!, "getUrlList") as? List<*>)?.firstOrNull() as? String
        }.getOrNull()?.let { url ->
            ProfileBadge.Icons.load(url) { bitmap -> bitmap?.let(avatar::setImageBitmap) }
        }
        val chips = LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            fun chip(text: String, color: Int, click: (() -> Unit)? = null) = addView(kit.text(text, Tux.Font.CAPTION_SEMIBOLD, color).apply {
                setPadding(kit.dp(10), kit.dp(4), kit.dp(10), kit.dp(4))
                background = kit.rounded(Sheet.withAlpha(color, 0x26), 12)
                click?.let { c -> setOnClickListener { c() } }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (childCount > 0) marginStart = kit.dp(6)
            })
            chip("Riba: " + if (account != null) s.accountConnected else s.accountOffline, if (account != null) p.accent else p.textSecondary)
            if (account != null && RibaAccount.permissions().isNotEmpty()) chip(s.roleAdmin, p.text)
            if (account != null && scam != null) chip("SCAM", Palette.PINK) { ProfileBadge.openScam(screen.activity, scam) }
        }
        return LinearLayout(screen.activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16))
            background = kit.ripple(kit.rounded(p.card, kit.cardRadius + 8), kit.rounded(0xFFFFFFFF.toInt(), kit.cardRadius + 8))
            if (uid != null) setOnClickListener { copy(screen, uid) }
            addView(avatar, LinearLayout.LayoutParams(size, size).apply { marginEnd = kit.dp(14) })
            addView(kit.vertical().apply {
                addView(kit.text(name ?: handle?.let { "@$it" } ?: s.accountTikTok, Tux.Font.TITLE).apply { maxLines = 1 })
                addView(kit.text(listOfNotNull(handle?.takeIf { name != null }?.let { "@$it" }, uid?.let { "UID $it" }).joinToString(" · "),
                    Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 1; setPadding(0, kit.dp(2), 0, kit.dp(8)) })
                addView(chips)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    /** The fish: balance large, today's take or the freeze, and the market and history one tap away. */
    private fun fishCard(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val fish = RibaFish.last
        val frozen = fish?.frozen
        val tint = if (frozen != null) Palette.PINK else p.accent
        fun pill(label: String, primary: Boolean, click: () -> Unit) = kit.text(label, Tux.Font.P1_SEMIBOLD, if (primary) p.onAccent else p.text).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            background = kit.ripple(kit.rounded(if (primary) p.accent else Sheet.blend(p.card, p.text, 0.08f), 22), kit.rounded(0xFFFFFFFF.toInt(), 22))
            setOnClickListener { click() }
        }
        return kit.vertical().apply {
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16))
            background = kit.rounded(Sheet.blend(p.card, tint, if (p.dark) 0.14f else 0.09f), kit.cardRadius + 8)
            addView(LinearLayout(screen.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(screen.activity).apply {
                    setImageDrawable(Glyph.fish(tint))
                    setPadding(kit.dp(9), kit.dp(9), kit.dp(9), kit.dp(9))
                    background = kit.rounded(Sheet.withAlpha(tint, 0x2E), 22)
                }, LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)).apply { marginEnd = kit.dp(12) })
                addView(kit.vertical().apply {
                    addView(kit.text(s.fish, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary))
                    addView(kit.text(fish?.balance?.toString() ?: "…", Tux.Font.LARGE).apply { textSize = 28f })
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                val today = fish?.rules?.let { "+${fish.earnedToday} / ${it.perDay}" }
                if (frozen == null && today != null) addView(kit.text(today, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary))
            })
            if (frozen != null) {
                addView(kit.text("${s.fishFrozen}: ${frozen.reason}", Tux.Font.CAPTION, Palette.PINK).apply { setPadding(0, kit.dp(10), 0, 0) })
            }
            addView(LinearLayout(screen.activity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(pill(s.market, true) { screen.push(MarketPage()) }, LinearLayout.LayoutParams(0, kit.dp(44), 1f).apply { marginEnd = kit.dp(8) })
                addView(pill(s.fishOpenHistory, false) { screen.push(FishPage()) }, LinearLayout.LayoutParams(0, kit.dp(44), 1f))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(14) })
        }
    }

    /** Everything owned: badges, frames, name effects. */
    private fun inventory(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val items = (RibaAccount.ownedBadges().map { badge ->
            kit.row(badge.name, badge.description.ifBlank { null }, ProfileBadge.fallback(badge, kit.dp(24))) {
                ProfileBadge.openBadge(screen.activity, badge)
            }.also { row ->
                val icon = row.getChildAt(0) as? ImageView
                ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
                    if (bitmap != null) icon?.setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
                }
            }
        } + RibaAccount.ownedFrames().map { frame ->
            kit.row(frame.name, s.tabFrames, null) { screen.push(BadgePage(BadgePage.FRAMES, trying = frame.id)) }.also { row ->
                val size = (kit.dp(20) * app.riba.feature.server.AvatarFrames.SCALE).toInt()
                row.addView(app.riba.ui.FramePreview(screen.activity, kit.dp(20), p.divider, own = false).apply { show(frame) }, 0,
                    LinearLayout.LayoutParams(size, size).apply { marginEnd = kit.dp(12) - (size - kit.dp(24)) })
            }
        } + RibaAccount.ownedEffects().map { effect ->
            kit.row(effect.name, "${s.tabEffects}: ${s.motionName(effect.effect ?: "none")}", Glyph.bolt(p.text)) {
                screen.push(BadgePage(BadgePage.EFFECTS))
            }
        }).ifEmpty { listOf(kit.row(s.inventoryEmpty, null, Glyph.bag(p.textSecondary), value = s.market) { screen.push(MarketPage()) }) }
        return kit.group(s.inventory, *items.toTypedArray(), note = s.inventoryNote)
    }

    private fun copy(screen: RibaScreen, text: String) {
        val clipboard = screen.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("TikTok", text))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(screen.activity, screen.strings.copied, Toast.LENGTH_SHORT).show()
    }
}
