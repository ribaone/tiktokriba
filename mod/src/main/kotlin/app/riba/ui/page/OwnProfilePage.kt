package app.riba.ui.page

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Account
import app.riba.core.Prefs
import app.riba.core.Reflect
import app.riba.feature.profile.OwnProfile
import app.riba.feature.server.ProfileBadge
import app.riba.feature.text.CommentCounts
import app.riba.ui.Glyph
import app.riba.ui.NumbersSheet
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Your own profile as this phone shows it: a preview of the header, the check,
 * and the three numbers, each "real" until set.
 */
class OwnProfilePage : Page() {
    /** Something was changed here: TikTok's header shows it after a restart. */
    private var changed = false

    override fun title(strings: Strings) = strings.ownProfile

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val root = kit.vertical()
        val user = Account.user(Riba.env)

        root.addView(preview(screen, user))

        root.addView(kit.group(
            null,
            kit.toggle(s.ownVerified, s.ownVerifiedHint, Glyph.check(p.text), Prefs.ownVerified) {
                Prefs.ownVerified = it
                OwnProfile.reload()
                changed = true
                screen.refresh()
            },
        ))

        val kinds = listOf('g' to s.ownFollowing, 'r' to s.ownFollowers, 'l' to s.ownLikes)
        val rows = kinds.map { (kind, label) ->
            val set = Prefs.ownCount(kind)
            val value = set?.let(OwnProfile::compact) ?: OwnProfile.real(kind)?.let { "${s.ownReal} · ${OwnProfile.compact(it)}" } ?: s.ownReal
            kit.row(label, icon = if (kind == 'l') Glyph.heart(p.text) else Glyph.person(p.text), value = value) { edit(screen) }
        }
        val reset = kit.row(s.ownReset, icon = Glyph.restart(p.text), end = null) {
            kinds.forEach { (kind, _) -> Prefs.setOwnCount(kind, null) }
            Prefs.ownVerified = false
            OwnProfile.reload()
            changed = true
            screen.refresh()
        }
        root.addView(kit.group(null, *rows.toTypedArray(), reset, note = s.ownNote))
        if (changed) {
            root.addView(kit.note(s.ownRestartNote))
            root.addView(kit.button(s.restart) { RibaScreen.restartTikTok(screen.activity) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(48)).apply {
                    setMargins(kit.dp(16), kit.dp(8), kit.dp(16), kit.dp(24))
                })
        }
        return root
    }

    /** All three numbers in one sheet: what is typed replaces them, an empty field gives the real one back. */
    private fun edit(screen: RibaScreen) {
        val s = screen.strings
        if (Account.user(Riba.env) == null) {
            Toast.makeText(screen.activity, s.ownSignedOut, Toast.LENGTH_SHORT).show()
            return
        }
        val kinds = listOf('g' to s.ownFollowing, 'r' to s.ownFollowers, 'l' to s.ownLikes)
        val now = kinds.map { (kind, label) -> label to (Prefs.ownCount(kind)?.toString() ?: "") }
        NumbersSheet.show(screen.activity, s.ownProfile, s.ownSheetHint, now, s.saveTitle) { typed ->
            kinds.forEachIndexed { i, (kind, _) ->
                val value = typed.getOrNull(i)?.let(CommentCounts::parse)
                Prefs.setOwnCount(kind, value?.takeIf { it != OwnProfile.real(kind) })
            }
            OwnProfile.reload()
            changed = true
            screen.activity.runOnUiThread { screen.refresh() }
        }
    }

    /**
     * The header as TikTok 48 lays it out: the name (with the check) and the
     * @username, the three counts under them, the avatar on the right.
     */
    private fun preview(screen: RibaScreen, user: Any?): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val context = screen.activity
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = kit.rounded(p.card, 16)
            setPadding(kit.dp(16), kit.dp(18), kit.dp(16), kit.dp(18))
        }
        val left = kit.vertical()
        val nickname = (Reflect.call(user, "getNickname") as? String)?.takeIf { it.isNotBlank() } ?: s.ownProfile
        left.addView(kit.text(nickname, Tux.Font.LARGE).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        // TikTok 48 puts the check after the @username.
        (Reflect.call(user, "getUniqueId") as? String)?.takeIf { it.isNotBlank() }?.let { handle ->
            left.addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, kit.dp(2), 0, 0)
                addView(kit.text("@$handle", Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 1 })
                if (Prefs.ownVerified) {
                    val size = kit.dp(14)
                    addView(ImageView(context).apply { setImageDrawable(check(size)) },
                        LinearLayout.LayoutParams(size, size).apply { marginStart = kit.dp(4) })
                }
            })
        }
        val stats = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        listOf('g' to s.ownFollowing, 'r' to s.ownFollowers, 'l' to s.ownLikes).forEach { (kind, label) ->
            val number = Prefs.ownCount(kind) ?: OwnProfile.real(kind)
            stats.addView(kit.vertical().apply {
                addView(kit.text(number?.let(OwnProfile::compact) ?: "–", Tux.Font.P1_SEMIBOLD).apply {
                    if (Prefs.ownCount(kind) != null) setTextColor(p.accent)
                })
                addView(kit.text(label, Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 1 })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        left.addView(stats, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = kit.dp(14)
        })
        card.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val avatar = ImageView(context).apply {
            background = kit.rounded(p.divider, 40)
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) = outline.setOval(0, 0, view.width, view.height)
            }
        }
        Account.avatarUrls(Riba.env).lastOrNull()?.let { url ->
            ProfileBadge.Icons.load(url) { bitmap -> if (bitmap != null) avatar.setImageBitmap(bitmap) }
        }
        card.addView(avatar, LinearLayout.LayoutParams(kit.dp(76), kit.dp(76)).apply { marginStart = kit.dp(12) })

        return kit.vertical().apply {
            addView(kit.text(s.ownPreview, Tux.Font.CAPTION_SEMIBOLD, p.textSecondary).apply {
                setPadding(kit.dp(16), kit.dp(20), kit.dp(16), kit.dp(8))
            })
            addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                setMargins(kit.dp(16), 0, kit.dp(16), 0)
            })
        }
    }

    /** TikTok's verified mark: a blue disc with a white check. */
    private fun check(size: Int): Drawable {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF3DA5F4.toInt() })
        Glyph.check(Color.WHITE).apply { setBounds(size / 5, size / 5, size * 4 / 5, size * 4 / 5) }.draw(canvas)
        return BitmapDrawable(null, bitmap)
    }
}
