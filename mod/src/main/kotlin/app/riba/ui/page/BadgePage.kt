package app.riba.ui.page

import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.feature.server.ProfileBadge
import app.riba.feature.server.Profiles
import app.riba.feature.server.RibaAccount
import app.riba.ui.FramePreview
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * The inventory, in three tabs: the badges this account owns (which one to
 * show next to the name, or none), its avatar frames (which one to wear, tried
 * on first in a preview of your own avatar) and its name effects (each opens
 * Name style with its animation). Under each, what the server lists for anyone
 * (the catalog) that this account lacks, with how to get it; frames from there
 * can be tried on too. [tab]: BADGES, FRAMES or EFFECTS; [trying]: the frame
 * to try on first.
 */
class BadgePage(private var tab: Int = BADGES, private var trying: String? = null) : Page() {
    /** A frame was picked to try on (else the one worn is shown): "" is no frame. */
    private var picked = trying != null
    private var catalog: List<Profiles.Badge> = emptyList()
    private var asked = false

    override fun title(strings: Strings) = strings.inventory

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        if (!asked) {
            asked = true
            RibaAccount.loadCatalog { items ->
                if (items == null) return@loadCatalog
                catalog = items
                if (screen.isShowing) screen.refresh()
            }
        }
        val badges = RibaAccount.ownedBadges()
        val owned = RibaAccount.ownedFrames()
        val effects = RibaAccount.ownedEffects()
        root.addView(kit.tabs(listOf(
            BADGES to "${s.tabBadges} · ${badges.size}", FRAMES to "${s.tabFrames} · ${owned.size}", EFFECTS to "${s.tabEffects} · ${effects.size}",
        ), tab) {
            tab = it
            screen.refresh()
        })
        when (tab) {
            FRAMES -> frames(screen, root, owned)
            EFFECTS -> effects(screen, root, effects)
            else -> badges(screen, root, badges)
        }
        return root.also { it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
    }

    /** Listed items of [kind] this account does not own. */
    private fun lacking(kind: String, owned: List<Profiles.Badge>) = catalog.filter { item -> item.kind == kind && owned.none { it.id == item.id } }

    /** The catalog's rows of [kind] (if any): each with how to get it. */
    private fun catalogGroup(screen: RibaScreen, rows: List<View>): View? {
        if (rows.isEmpty()) return null
        return screen.kit.group(screen.strings.catalog, *rows.toTypedArray(), note = screen.strings.catalogNote)
    }

    private fun getting(item: Profiles.Badge, s: Strings) = item.hint ?: item.description.ifBlank { null } ?: s.locked

    /** A row with [badge]'s picture, which replaces the coloured disc when it loads. */
    private fun pictured(screen: RibaScreen, badge: Profiles.Badge, subtitle: String?, end: android.graphics.drawable.Drawable?, onClick: () -> Unit): View =
        screen.kit.row(badge.name, subtitle, ProfileBadge.fallback(badge, screen.kit.dp(24)), end = end, onClick = onClick).also { row ->
            val icon = row.getChildAt(0) as? ImageView
            ProfileBadge.Icons.load(badge.iconUrl) { bitmap ->
                if (bitmap != null) icon?.setImageDrawable(BitmapDrawable(screen.activity.resources, bitmap))
            }
        }

    private fun effects(screen: RibaScreen, root: LinearLayout, owned: List<Profiles.Badge>) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val inUse = RibaAccount.nameStyle()?.animation
        if (owned.isEmpty()) {
            root.addView(kit.note(s.effectsEmpty).apply { setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8)) })
        } else {
            val rows = owned.map { effect ->
                val animation = effect.effect ?: "none"
                effectRow(screen, effect, s.motionName(animation), if (animation == inUse) Glyph.check(p.accent) else null) {
                    screen.push(NameStylePage(animation))
                }
            }
            root.addView(kit.group(s.effectsOwned, *rows.toTypedArray(), note = s.effectsNote))
        }
        catalogGroup(screen, lacking("effect", owned).map { effect ->
            effectRow(screen, effect, getting(effect, s), Glyph.lock(p.textSecondary)) { screen.push(NameStylePage(effect.effect)) }
        })?.let(root::addView)
    }

    /** A row with [effect]'s name and, at its start, your own name moving that way. */
    private fun effectRow(screen: RibaScreen, effect: Profiles.Badge, subtitle: String, end: android.graphics.drawable.Drawable?, onClick: () -> Unit): View {
        val kit = screen.kit
        return kit.row(effect.name, subtitle, null, end = end, onClick = onClick).also { row ->
            val style = (RibaAccount.nameStyle() ?: NameStylePage.DEFAULT).copy(animation = effect.effect ?: "none")
            row.addView(NameStylePage.sample(screen, "Aa", style, Tux.Font.BODY_SEMIBOLD, screen.palette.text), 0,
                LinearLayout.LayoutParams(kit.dp(44), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(8) })
        }
    }

    private fun badges(screen: RibaScreen, root: LinearLayout, owned: List<Profiles.Badge>) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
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
        catalogGroup(screen, lacking("badge", owned).map { badge ->
            pictured(screen, badge, getting(badge, s), Glyph.lock(p.textSecondary)) { ProfileBadge.openBadge(screen.activity, badge) }
        })?.let(root::addView)
    }

    private fun frames(screen: RibaScreen, root: LinearLayout, owned: List<Profiles.Badge>) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val offered = lacking("frame", owned)
        if (owned.isEmpty() && offered.isEmpty()) {
            root.addView(kit.note(s.framesEmpty).apply { setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8)) })
            return
        }
        val worn = RibaAccount.shownFrame()?.id
        val chosen = if (picked) trying?.takeIf { id -> owned.any { it.id == id } || offered.any { it.id == id } } else worn
        val item = owned.firstOrNull { it.id == chosen } ?: offered.firstOrNull { it.id == chosen }
        // A frame from the catalog, tried on: it cannot be put on yet.
        val foreign = item != null && owned.none { it.id == item.id }

        // The preview: your avatar with the frame being tried on, its name, and putting it on.
        val card = kit.vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            background = kit.rounded(p.card, 16)
            setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(16))
        }
        val preview = FramePreview(screen.activity, kit.dp(96), p.divider).apply { show(item) }
        val side = (kit.dp(96) * app.riba.feature.server.AvatarFrames.SCALE).toInt()
        card.addView(preview, LinearLayout.LayoutParams(side, side))
        card.addView(kit.text(item?.name ?: s.frameNone, Tux.Font.BODY_SEMIBOLD).apply {
            gravity = Gravity.CENTER
            setPadding(0, kit.dp(12), 0, 0)
        })
        card.addView(kit.text(if (foreign) s.frameNotYours else if (chosen == worn) s.frameWorn else s.frameTrying, Tux.Font.CAPTION, p.textSecondary).apply {
            gravity = Gravity.CENTER
            setPadding(0, kit.dp(2), 0, 0)
        })
        item?.description?.takeIf { it.isNotBlank() }?.let {
            card.addView(kit.text(it, Tux.Font.P2, p.textSecondary).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(6), 0, 0)
            })
        }
        if (foreign && item != null) {
            card.addView(kit.text("${s.howToGet}: ${getting(item, s)}", Tux.Font.P2, p.text).apply {
                gravity = Gravity.CENTER
                setPadding(0, kit.dp(10), 0, 0)
            })
            card.addView(kit.button(s.promoActivate, primary = false) { screen.push(PromoPage()) }.apply {
                background = kit.rounded(p.background, 8)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = kit.dp(16)
            })
        } else if (chosen != worn) {
            lateinit var button: View
            button = kit.button(if (chosen == null) s.frameTakeOff else s.framePutOn) {
                button.isEnabled = false
                RibaAccount.chooseFrame(chosen) { ok ->
                    if (!screen.isShowing) return@chooseFrame
                    if (ok) {
                        picked = false
                        screen.refresh()
                    } else {
                        button.isEnabled = true
                        Toast.makeText(screen.activity, s.badgeNotSaved, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            card.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = kit.dp(16)
            })
        }
        root.addView(card, kit.fullWidth(top = kit.dp(16)))

        fun tryOn(id: String?) {
            trying = id
            picked = true
            screen.refresh()
        }

        fun mark(id: String?) = when (id) {
            worn -> Glyph.check(p.accent)
            chosen -> Glyph.eye(p.textSecondary)
            else -> null
        }

        fun frameRow(frame: Profiles.Badge, subtitle: String?, end: android.graphics.drawable.Drawable?) =
            kit.row(frame.name, subtitle, null, end = end) { tryOn(frame.id) }.also { row ->
                // A small picture of the frame alone at the start of the row.
                val thumb = FramePreview(screen.activity, kit.dp(26), p.divider, own = false).apply { show(frame) }
                val size = (kit.dp(26) * app.riba.feature.server.AvatarFrames.SCALE).toInt()
                row.addView(thumb, 0, LinearLayout.LayoutParams(size, size).apply { marginEnd = kit.dp(10) })
            }

        if (owned.isNotEmpty()) {
            val rows = owned.map { frame -> frameRow(frame, frame.description.ifBlank { null }, mark(frame.id)) }
            val none = kit.row(s.frameNone, s.frameNoneHint, null, end = mark(null)) { tryOn(null) }
            root.addView(kit.group(s.framesOwned, *rows.toTypedArray(), none, note = s.framesNote))
        }
        catalogGroup(screen, offered.map { frame ->
            frameRow(frame, getting(frame, s), if (frame.id == chosen) Glyph.eye(p.textSecondary) else Glyph.lock(p.textSecondary))
        })?.let(root::addView)
    }

    companion object {
        const val BADGES = 0
        const val FRAMES = 1
        const val EFFECTS = 2
    }
}
