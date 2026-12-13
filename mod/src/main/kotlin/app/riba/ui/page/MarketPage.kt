package app.riba.ui.page

import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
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
 * The market: profile decorations (badges, frames, name effects) sold for
 * fish, two to a row with the price; tapping one asks before buying. Bought
 * items go to the inventory like any other.
 */
class MarketPage : Page() {
    override fun title(strings: Strings) = strings.market

    private var market: RibaFish.Market? = null
    private var asked = false
    private var failed = false
    private var busy = false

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
            load(screen)
        }
        val m = market
        root.addView(kit.group(
            null,
            kit.row(s.fishBalance, null, Glyph.fish(p.text), value = m?.balance?.toString() ?: (if (failed) s.fishOffline else "…")) {
                screen.push(FishPage())
            },
            *listOfNotNull(m?.frozen?.let { kit.row(s.fishFrozen, it.reason, Glyph.lock(Palette.PINK), end = null) }).toTypedArray(),
        ))
        if (m == null) return root
        if (m.items.isEmpty()) {
            root.addView(kit.group(null, kit.row(s.marketEmpty, end = null), note = s.marketHint))
            return root
        }
        val grid = kit.vertical().apply { layoutParams = kit.fullWidth(top = kit.dp(12)) }
        m.items.chunked(2).forEach { pair ->
            val line = LinearLayout(screen.activity).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, offer ->
                line.addView(tile(screen, offer, m), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i == 1) marginStart = kit.dp(10)
                    bottomMargin = kit.dp(10)
                })
            }
            if (pair.size == 1) line.addView(View(screen.activity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = kit.dp(10) })
            grid.addView(line)
        }
        root.addView(grid)
        root.addView(kit.note(s.marketHint).apply { setPadding(kit.dp(16), kit.dp(4), kit.dp(16), kit.dp(16)) })
        return root
    }

    private fun load(screen: RibaScreen) {
        RibaFish.market { got ->
            if (got != null) { market = got; failed = false } else failed = true
            if (screen.isTop(this)) screen.refresh()
        }
    }

    private fun tile(screen: RibaScreen, offer: RibaFish.Offer, m: RibaFish.Market): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val item = offer.item
        val size = kit.dp(56)
        return kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(kit.dp(12), kit.dp(16), kit.dp(12), kit.dp(14))
            background = kit.ripple(kit.rounded(p.card, kit.cardRadius + 8), kit.rounded(0xFFFFFFFF.toInt(), kit.cardRadius + 8))
            isClickable = true
            if (item.isFrame) {
                addView(app.riba.ui.FramePreview(screen.activity, kit.dp(26), p.divider, own = false).apply { show(item) },
                    LinearLayout.LayoutParams(size, size))
            } else {
                addView(ImageView(screen.activity).apply {
                    setImageDrawable(ProfileBadge.fallback(item, size))
                    ProfileBadge.Icons.load(item.iconUrl) { bitmap ->
                        if (bitmap != null) setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
                    }
                }, LinearLayout.LayoutParams(size, size))
            }
            addView(kit.text(item.name, Tux.Font.P1_SEMIBOLD).apply {
                gravity = Gravity.CENTER
                maxLines = 2
                setPadding(0, kit.dp(10), 0, 0)
            })
            val kind = when { item.isFrame -> s.tabFrames; item.isEffect -> s.tabEffects; else -> s.kindBadge }
            addView(kit.text(kind, Tux.Font.CAPTION, p.textSecondary).apply { gravity = Gravity.CENTER })
            val poor = m.balance < offer.price || m.frozen != null
            addView(LinearLayout(screen.activity).apply {
                gravity = Gravity.CENTER
                setPadding(kit.dp(12), 0, kit.dp(12), 0)
                minimumHeight = kit.dp(34)
                background = kit.rounded(if (offer.owned || poor) Sheet.blend(p.card, p.text, 0.1f) else p.accent, 17)
                val fg = if (offer.owned || poor) p.textSecondary else p.onAccent
                if (offer.owned) addView(kit.text(s.marketOwned, Tux.Font.CAPTION_SEMIBOLD, fg)) else {
                    addView(kit.icon(Glyph.fish(fg), 16), LinearLayout.LayoutParams(kit.dp(16), kit.dp(16)).apply { marginEnd = kit.dp(5) })
                    addView(kit.text(offer.price.toString(), Tux.Font.CAPTION_SEMIBOLD, fg))
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(10) })
            setOnClickListener {
                when {
                    offer.owned -> screen.push(AccountPage())
                    m.frozen != null -> toast(screen, s.fishFrozen)
                    m.balance < offer.price -> toast(screen, s.marketPoor)
                    else -> confirm(screen, offer)
                }
            }
        }
    }

    private fun confirm(screen: RibaScreen, offer: RibaFish.Offer) {
        val s = screen.strings
        Sheet.show(screen.activity, offer.item.name, emptyList(), body = s.marketConfirm(offer.item.name, offer.price), buttons = listOf(
            Sheet.Button(s.marketBuy(offer.price), primary = true) { buy(screen, offer) },
            Sheet.Button(s.cancel),
        ))
    }

    private fun buy(screen: RibaScreen, offer: RibaFish.Offer) {
        if (busy) return
        busy = true
        val s = screen.strings
        RibaFish.buy(offer.item.id) { result ->
            busy = false
            toast(screen, when (result) {
                is RibaFish.Buy.Done -> s.marketDone
                is RibaFish.Buy.Frozen -> s.fishFrozen
                RibaFish.Buy.Poor -> s.marketPoor
                RibaFish.Buy.Owned -> s.marketOwnedAlready
                RibaFish.Buy.Offline -> s.fishOffline
            })
            load(screen)
        }
    }

    private fun toast(screen: RibaScreen, text: String) = Toast.makeText(screen.activity, text, Toast.LENGTH_SHORT).show()
}
