package app.riba.ui.page

import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import app.riba.core.Prefs
import app.riba.feature.lang.Langs
import app.riba.feature.server.News
import app.riba.ui.Avatars
import app.riba.ui.Glyph
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** What happened around one's languages and comments, newest first. Opening the page marks it all read. */
class NotificationsPage : Page() {
    override fun title(strings: Strings) = strings.notifications

    private var items: List<News.Item>? = null
    private var next: String? = null
    private var failure: String? = null

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        root.addView(kit.group(null, kit.toggle(s.newsBanner, s.newsBannerHint, Glyph.bubble(screen.palette.text), Prefs.newsBanner) { Prefs.newsBanner = it }))
        val list = items
        if (list == null && failure == null) load(screen, null)
        fun say(text: String) = root.addView(kit.note(text).apply { gravity = Gravity.CENTER; setPadding(kit.dp(32), kit.dp(40), kit.dp(32), kit.dp(16)) })
        if (list == null && failure == null) say(s.langLoading)
        if (list != null && list.isEmpty()) say(s.newsEmpty)
        for (item in list.orEmpty()) root.addView(row(screen, item))
        failure?.let {
            say(it)
            root.addView(kit.button(s.langRetry, primary = false) { load(screen, next) }, kit.fullWidth())
        }
        if (next != null && failure == null) root.addView(kit.button(s.langMore, primary = false) { load(screen, next) }, kit.fullWidth(top = kit.dp(12)))
        return root
    }

    private fun load(screen: RibaScreen, cursor: String?) = News.load(cursor) { answer ->
        failure = if (answer.value == null) LangParts.why(screen.strings, answer) else null
        answer.value?.let { page ->
            if (cursor == null) page.items.firstOrNull()?.let { News.seen(it.createdAt) }
            items = (if (cursor == null) emptyList() else items.orEmpty()) + page.items
            next = page.next
        }
        if (screen.isTop(this)) screen.refresh()
    }

    private fun row(screen: RibaScreen, item: News.Item) = screen.kit.run {
        val s = screen.strings
        LinearLayout(context).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = ripple()
            item.languageId?.let { id -> setOnClickListener { open(screen, item, id) } }
            addView(Avatars.view(this@run, item.actor?.name ?: item.language ?: "R", listOfNotNull(item.actor?.avatar)),
                LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
            addView(vertical().apply {
                addView(text(s.news(item), Tux.Font.P1_SEMIBOLD))
                item.text?.let { said ->
                    addView(text(said, Tux.Font.P1, palette.textSecondary).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) })
                }
                addView(text(s.ago(item.createdAt), Tux.Font.CAPTION, palette.textSecondary).apply { setPadding(0, dp(4), 0, 0) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (!item.read) addView(View(context).apply { background = rounded(palette.accent, 4) },
                LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginStart = dp(12); topMargin = dp(8) })
        }
    }

    private fun open(screen: RibaScreen, item: News.Item, id: String) = Langs.open(id) { answer ->
        val language = answer.value ?: return@open LangParts.toast(screen, LangParts.why(screen.strings, answer))
        // An answer is in one's own thread; a new comment is among the newest.
        screen.push(LanguagePage(language, when (item.kind) {
            "reply", "comment_likes" -> "me"
            "comment" -> "all"
            else -> null
        }))
    }
}
