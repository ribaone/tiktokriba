package app.riba.ui.page

import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import app.riba.Riba
import app.riba.core.Diary
import app.riba.feature.lang.Change
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.feature.lang.NxTexts
import app.riba.ui.Glyph
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/** What the language pages share. */
internal object LangParts {
    fun toast(screen: RibaScreen, text: String) = Toast.makeText(screen.activity, text, Toast.LENGTH_LONG).show()

    fun why(s: Strings, answer: Langs.Answer<*>): String = when (answer.failure) {
        Langs.Failure.OFFLINE -> s.promoOffline
        Langs.Failure.SIGNED_OUT -> s.langSignIn
        Langs.Failure.GONE -> s.langGone
        Langs.Failure.TOO_OFTEN -> s.langTooOften
        else -> when (answer.code) {
            "too_many_languages" -> s.langTooMany
            "comments_off" -> s.langCommentsClosed
            "comment_filtered" -> s.langCommentFiltered
            "publishing_off" -> s.langPublishingOff
            "comments_disabled" -> s.langCommentsDisabled
            "publish_banned" -> banned(s, Langs.rules.publishBan) ?: s.langRefused
            "comments_banned" -> banned(s, Langs.rules.commentsBan) ?: s.langCommentsBanned
            else -> s.langRefused
        }
    }

    fun banned(s: Strings, ban: Langs.Rules.Ban?): String? = ban?.let {
        s.langBanned(if (it.kind == "publish") s.langPublishBanned else s.langCommentsBanned, it.until, it.reason)
    }

    /** The author's TikTok profile, over the mod's screen: Back returns to it. */
    fun openProfile(screen: RibaScreen, uid: String) {
        runCatching {
            screen.activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("snssdk1233://user/profile/$uid")).setPackage(screen.activity.packageName))
        }.onFailure { Diary.w("lang", "could not open a profile", it) }
    }

    /** Installs a language and says how it went; [done] on success. */
    fun install(
        screen: RibaScreen, name: String, base: String, strings: Map<String, Change>,
        remote: String?, version: Int, draft: String?, cover: Int, done: (Boolean) -> Unit,
    ) = Langs.background({ LangEngine.apply(Riba.env, name, base, strings, remote, version, draft, cover) }) { n ->
        val s = screen.strings
        if (n == null || n == 0) toast(screen, s.langNotHere) else if (n < strings.size) toast(screen, s.langPartly(n, strings.size))
        done(n != null && n > 0)
    }

    /** "TikTok shows the change after a restart" with the button, once there is a change to show. */
    fun restart(screen: RibaScreen, root: LinearLayout) {
        if (!LangEngine.restartNeeded) return
        val kit = screen.kit
        root.addView(kit.note(screen.strings.langRestartNote), kit.fullWidth(top = kit.dp(8)))
        root.addView(kit.button(screen.strings.restart) { RibaScreen.restartTikTok(screen.activity) }, kit.fullWidth(top = kit.dp(4)))
    }

    /** Downloads, likes, comments: small numbers with their signs. */
    fun stats(screen: RibaScreen, language: Langs.Remote, grey: Int = screen.palette.textSecondary) = LinearLayout(screen.activity).apply {
        val kit = screen.kit
        gravity = Gravity.CENTER_VERTICAL
        fun stat(icon: Drawable, n: Int) {
            addView(kit.icon(icon, 15))
            addView(kit.text(screen.strings.short(n), Tux.Font.CAPTION_SEMIBOLD, grey).apply { maxLines = 1; setPadding(kit.dp(3), 0, kit.dp(12), 0) })
        }
        stat(Glyph.download(grey), language.downloads)
        stat(Glyph.heart(grey, fill = language.liked), language.likes)
        if (Langs.rules.comments) stat(Glyph.bubble(grey), language.comments)
    }

    /** One of a few, in a sheet, the current one ticked. */
    fun <T> choose(screen: RibaScreen, title: String, options: List<Pair<T, String>>, chosen: T, pick: (T) -> Unit) =
        Sheet.show(screen.activity, title, options.map { (option, label) -> tick(label, option == chosen) { pick(option) } })

    fun tick(label: String, on: Boolean, action: () -> Unit) =
        Sheet.Option(label, null, { color -> if (on) Glyph.check(color) else ColorDrawable(Color.TRANSPARENT) }, action = action)

    /** A text before, struck through, and after. */
    fun change(screen: RibaScreen, change: Change) = screen.kit.run {
        vertical(
            text(change.from, Tux.Font.CAPTION, palette.textSecondary).apply {
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                paintFlags = paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            },
            text(change.to, Tux.Font.BODY_SEMIBOLD).apply {
                maxLines = 6
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(3), 0, 0)
            },
        ).apply { setPadding(dp(16), dp(10), dp(16), dp(10)) }
    }

    private val ELEMENTS = listOf(
        "Following", "For You", "Followers", "Likes", "Follow", "Message", "Add comment...", "Home", "Friends", "Inbox", "Profile",
    )

    /** The preview's texts in the base language, by their English; kept for the last base. */
    @Volatile private var known: Pair<String, Map<String, String>>? = null

    private fun elements(base: String): Map<String, String> {
        known?.takeIf { it.first == base }?.let { return it.second }
        val assets = Riba.env.base.assets
        val keys = NxTexts.load(assets, NxTexts.ENGLISH)?.all.orEmpty().filter { it.second in ELEMENTS && it.first.startsWith("s:") }
        val texts = NxTexts.load(assets, base)
        // One English text has many places, and not all are translated alike: the usual translation.
        val found = keys.groupBy({ it.second }, { texts?.text(it.first) ?: it.second })
            .mapValues { (_, list) -> list.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key }
        known = base to found
        return found
    }

    /** Pieces of TikTok as they look in the language: feed tabs, a profile, the comment field, the bottom bar. */
    fun preview(screen: RibaScreen, base: String, strings: Map<String, Change>): View {
        val kit = screen.kit
        val p = screen.palette
        val card = kit.vertical().apply {
            background = kit.rounded(p.card, 16)
            setPadding(kit.dp(12), kit.dp(16), kit.dp(12), kit.dp(12))
            minimumHeight = kit.dp(216)
        }
        Langs.background({
            val changed = strings.entries.filter { it.key.startsWith("s:") }.groupBy({ it.value.from }, { it.value.to })
                .mapValues { (_, list) -> list.groupingBy { it }.eachCount().maxByOrNull { it.value }!!.key }
            elements(base).mapValues { (_, text) -> changed[text] ?: text }
        }) { texts ->
            fun say(english: String) = texts?.get(english) ?: english
            fun line(vararg views: View, top: Int) = LinearLayout(screen.activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                for (view in views) addView(view, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = kit.dp(3)
                    marginEnd = kit.dp(3)
                })
                card.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = kit.dp(top) })
            }
            fun label(value: String, font: Int = Tux.Font.CAPTION, color: Int = p.text) = kit.text(value, font, color).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            fun stat(number: String, english: String) = kit.vertical(label(number, Tux.Font.P1_SEMIBOLD), label(say(english), color = p.textSecondary))
                .apply { gravity = Gravity.CENTER_HORIZONTAL }
            fun button(english: String, primary: Boolean) = label(say(english), Tux.Font.P1_SEMIBOLD, if (primary) p.onAccent else p.text).apply {
                background = kit.rounded(if (primary) p.accent else p.divider, 8)
                setPadding(kit.dp(8), kit.dp(10), kit.dp(8), kit.dp(10))
            }
            card.removeAllViews()
            line(label(say("Following"), Tux.Font.P1_SEMIBOLD, p.textSecondary), label(say("For You"), Tux.Font.P1_SEMIBOLD), top = 0)
            line(stat("128", "Following"), stat("4096", "Followers"), stat("65,5K", "Likes"), top = 16)
            line(button("Follow", true), button("Message", false), top = 14)
            line(label(say("Add comment..."), color = p.textSecondary).apply {
                gravity = Gravity.START
                background = kit.rounded(p.divider, 18)
                setPadding(kit.dp(14), kit.dp(10), kit.dp(14), kit.dp(10))
            }, top = 10)
            line(label(say("Home")), *listOf("Friends", "Inbox", "Profile").map { label(say(it), color = p.textSecondary) }.toTypedArray(), top = 14)
        }
        return kit.vertical().apply {
            addView(caption(screen, screen.strings.langPreview))
            addView(card, kit.fullWidth())
        }
    }

    fun caption(screen: RibaScreen, text: String) = screen.kit.run {
        text(text, Tux.Font.CAPTION_SEMIBOLD, palette.textSecondary).apply { setPadding(dp(16), dp(20), dp(16), dp(8)) }
    }
}
