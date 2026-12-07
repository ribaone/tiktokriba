package app.riba.ui.page

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import app.riba.feature.lang.Langs
import app.riba.ui.Avatars
import app.riba.ui.Glyph
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Tux

/**
 * The comments under a language, the way TikTok shows its own: avatars, a heart
 * on the right, replies folded under their comment, the field at the bottom.
 * [counted] runs when their number changed.
 */
internal class LangComments(var language: Langs.Remote, private var sort: String, private var by: String, private val counted: () -> Unit) {
    /** A comment and what is open of its replies. */
    private class Thread(val top: Langs.Comment) {
        val replies = ArrayList<Langs.Comment>()
        var next: String? = null
        var open = false
        var loading = false
    }

    private var threads: List<Thread>? = null
    private var next: String? = null
    private var failure: String? = null
    private var asked = 0

    private var text = ""
    private var replyTo: Langs.Comment? = null
    private var sending = false
    private val liking = HashSet<String>()

    private var listBox: LinearLayout? = null
    private var barBox: LinearLayout? = null
    private var field: EditText? = null

    fun list(screen: RibaScreen): View = screen.kit.vertical().also {
        listBox = it
        if (threads == null && failure == null) load(screen, null)
        draw(screen)
    }

    fun composer(screen: RibaScreen): View = screen.kit.vertical().also {
        barBox = it
        drawBar(screen)
    }

    /** Whether the field was drawn closed. */
    private var shut = false

    /** The server's rules came: they may close the field or open it again. */
    fun ruled(screen: RibaScreen) {
        if (closed() != null || shut) drawBar(screen)
    }

    /** Why this account cannot write here, as a text for it; null when it can. */
    private fun closed(): ((app.riba.ui.Strings) -> String)? = when {
        Langs.rules.commentsBan != null -> { s -> LangParts.banned(s, Langs.rules.commentsBan)!! }
        language.commentsOff && !language.mine -> { s -> s.langCommentsClosed }
        else -> null
    }

    private fun load(screen: RibaScreen, cursor: String?) {
        val ask = ++asked
        Langs.comments(language.id, sort, by, cursor) { answer ->
            if (ask != asked) return@comments
            val page = answer.value
            failure = if (page == null) LangParts.why(screen.strings, answer) else null
            if (page != null) {
                // One written meanwhile may come again with the next page.
                val had = if (cursor == null) emptyList() else threads.orEmpty()
                threads = had + page.items.filter { c -> had.none { it.top.id == c.id } }.map(::Thread)
                next = page.next
            }
            draw(screen)
        }
    }

    private fun reload(screen: RibaScreen) {
        threads = null
        next = null
        failure = null
        load(screen, null)
        draw(screen)
    }

    private fun draw(screen: RibaScreen) {
        val root = listBox ?: return
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        root.removeAllViews()
        root.addView(LinearLayout(screen.activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(2))
            addView(kit.chip(if (sort == "popular") s.langCommentsPopular else s.langCommentsNew, on = false, opens = true) { filter(screen) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.dp(34)))
            if (by != "all") addView(kit.chip(if (by == "author") s.langCommentsAuthor else s.langCommentsMine, on = true) {
                by = "all"
                reload(screen)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.dp(34)).apply { marginStart = kit.dp(8) })
        })
        val list = threads
        fun say(text: String) = root.addView(kit.text(text, Tux.Font.P1, p.textSecondary).apply {
            gravity = Gravity.CENTER
            setPadding(kit.dp(32), kit.dp(40), kit.dp(32), kit.dp(24))
        })
        if (list == null && failure == null) say(s.langLoading)
        if (list != null && list.isEmpty()) say(if (by == "all") s.langNoComments else s.langNoneFound)
        for (thread in list.orEmpty()) thread(screen, root, thread)
        if (next != null && failure == null) root.addView(kit.button(s.langMore, primary = false) { load(screen, next) }, kit.fullWidth(top = kit.dp(16)))
        failure?.let {
            say(it)
            root.addView(kit.button(s.langRetry, primary = false) { if (threads == null) reload(screen) else load(screen, next) }, kit.fullWidth())
        }
    }

    private fun filter(screen: RibaScreen) {
        val s = screen.strings
        fun set(sort: String = this.sort, by: String = this.by) {
            this.sort = sort
            this.by = by
            reload(screen)
        }
        Sheet.show(screen.activity, s.langCommentFilter, buildList {
            add(LangParts.tick(s.langCommentsPopular, sort == "popular") { set(sort = "popular") })
            add(LangParts.tick(s.langCommentsNew, sort == "new") { set(sort = "new") })
            add(LangParts.tick(s.langCommentsAuthor, by == "author") { set(by = if (by == "author") "all" else "author") })
            add(LangParts.tick(s.langCommentsMine, by == "me") { set(by = if (by == "me") "all" else "me") })
            if (language.mine) add(Sheet.Option(s.langCommentSettings, if (Langs.rules.commentWords) s.langCommentSettingsHint else null, Glyph::filter) { screen.push(LangCommentSettingsPage(language)) })
        })
    }

    private fun thread(screen: RibaScreen, root: LinearLayout, thread: Thread) {
        val kit = screen.kit
        val s = screen.strings
        root.addView(comment(screen, thread.top, thread))
        if (thread.open) for (reply in thread.replies) root.addView(comment(screen, reply, thread))
        if (thread.top.replies == 0) return
        fun link(label: String, action: () -> Unit) = kit.text(label, Tux.Font.CAPTION_SEMIBOLD, screen.palette.textSecondary).apply {
            setPadding(0, kit.dp(10), kit.dp(16), kit.dp(4))
            setOnClickListener { action() }
        }
        root.addView(LinearLayout(screen.activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(60), 0, kit.dp(16), 0)
            addView(View(screen.activity).apply { setBackgroundColor(screen.palette.divider) },
                LinearLayout.LayoutParams(kit.dp(24), maxOf(1, kit.dp(1))).apply { marginEnd = kit.dp(8); topMargin = kit.dp(3) })
            when {
                thread.loading -> addView(link(s.langLoading) {})
                !thread.open -> addView(link(s.langReplies(thread.top.replies)) { replies(screen, thread) })
                else -> {
                    if (thread.next != null) addView(link(s.langMoreReplies) { replies(screen, thread) })
                    addView(link(s.langHideReplies) {
                        thread.open = false
                        draw(screen)
                    })
                }
            }
        })
    }

    /** Opens the replies, or loads the next of them. */
    private fun replies(screen: RibaScreen, thread: Thread) {
        val more = thread.open
        if (!more && thread.replies.size >= thread.top.replies) {
            thread.open = true
            return draw(screen)
        }
        thread.loading = true
        draw(screen)
        Langs.replies(language.id, thread.top.id, if (more) thread.next else null) { answer ->
            thread.loading = false
            val page = answer.value
            if (page == null) LangParts.toast(screen, LangParts.why(screen.strings, answer))
            else {
                if (!more) thread.replies.clear()
                // One's own new reply stands at the end already.
                thread.replies.removeAll { had -> page.items.any { it.id == had.id } }
                thread.replies += page.items
                thread.next = page.next
                thread.open = true
            }
            draw(screen)
        }
    }

    private fun comment(screen: RibaScreen, c: Langs.Comment, thread: Thread): View = screen.kit.run {
        val s = screen.strings
        val grey = palette.textSecondary
        val reply = c.parent != null
        val side = dp(if (reply) 24 else 34)
        val name = SpannableStringBuilder(c.author.name)
        if (c.author.uid == language.author.uid) {
            name.append(" · ").append(s.langByAuthor)
            name.setSpan(ForegroundColorSpan(Palette.PINK), name.length - s.langByAuthor.length, name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        c.replyTo?.let { name.append(" ▸ ").append(it.name) }
        LinearLayout(context).apply {
            setPadding(dp(if (reply) 60 else 16), dp(if (reply) 12 else 16), dp(8), 0)
            setOnClickListener { answer(screen, c) }
            setOnLongClickListener {
                menu(screen, c, thread)
                true
            }
            addView(Avatars.view(this@run, c.author.name, listOfNotNull(c.author.avatar)).apply {
                setOnClickListener { LangParts.openProfile(screen, c.author.uid) }
            }, LinearLayout.LayoutParams(side, side).apply { marginEnd = dp(10) })
            addView(vertical().apply {
                addView(text(name, Tux.Font.CAPTION_SEMIBOLD, grey).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    setOnClickListener { LangParts.openProfile(screen, c.author.uid) }
                })
                addView(text(c.text, Tux.Font.P1).apply {
                    setPadding(0, dp(3), 0, 0)
                    setLineSpacing(0f, 1.12f)
                })
                addView(LinearLayout(context).apply {
                    setPadding(0, dp(6), 0, 0)
                    addView(text(s.ago(c.createdAt), Tux.Font.CAPTION, grey).apply { setPadding(0, 0, dp(14), 0) })
                    addView(text(s.langReply, Tux.Font.CAPTION_SEMIBOLD, grey).apply { setPadding(0, 0, dp(14), 0) })
                    if (c.likedByAuthor) addView(text(s.langLikedByAuthor, Tux.Font.CAPTION, grey).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(vertical().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(0, dp(10), 0, dp(4))
                contentDescription = "Like"
                setOnClickListener { like(screen, c) }
                addView(icon(Glyph.heart(if (c.liked) Palette.PINK else grey, fill = c.liked), 20))
                addView(text(if (c.likes > 0) s.short(c.likes) else "", Tux.Font.SMALL, grey).apply { maxLines = 1; gravity = Gravity.CENTER; setPadding(0, dp(2), 0, 0) })
            }, LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun like(screen: RibaScreen, c: Langs.Comment) {
        if (!liking.add(c.id)) return
        val now = !c.liked
        // At once, as in TikTok; back if the server refuses.
        fun show(liked: Boolean, likes: Int) {
            c.liked = liked
            c.likes = likes
            if (language.mine) c.likedByAuthor = liked
            draw(screen)
        }
        val before = c.likes
        show(now, before + if (now) 1 else -1)
        Langs.likeComment(language.id, c.id, now) { answer ->
            liking -= c.id
            val likes = answer.value
            if (likes != null) return@likeComment show(now, likes)
            show(!now, before)
            LangParts.toast(screen, LangParts.why(screen.strings, answer))
        }
    }

    private fun menu(screen: RibaScreen, c: Langs.Comment, thread: Thread) {
        val s = screen.strings
        Sheet.show(screen.activity, null, buildList {
            add(Sheet.Option(s.langReply, null, Glyph::bubble) { answer(screen, c) })
            add(Sheet.Option(s.langCopy, null, Glyph::document) {
                (screen.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("", c.text))
            })
            if (c.canDelete) add(Sheet.Option(s.langDelete, null, Glyph::trash) { delete(screen, c, thread) })
        })
    }

    private fun delete(screen: RibaScreen, c: Langs.Comment, thread: Thread) = Langs.deleteComment(language.id, c.id) { answer ->
        if (answer.failure != null) return@deleteComment LangParts.toast(screen, LangParts.why(screen.strings, answer))
        if (c === thread.top) {
            threads = threads.orEmpty() - thread
            language.comments -= 1 + c.replies
        } else {
            thread.replies -= c
            thread.top.replies--
            language.comments--
        }
        if (replyTo?.id == c.id || replyTo?.parent == c.id) {
            replyTo = null
            drawBar(screen)
        }
        counted()
        draw(screen)
    }

    private fun keyboard(screen: RibaScreen) = screen.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    private fun answer(screen: RibaScreen, c: Langs.Comment) {
        if (closed() != null) return
        replyTo = c
        drawBar(screen)
        field?.let {
            it.requestFocus()
            it.post { keyboard(screen).showSoftInput(it, 0) }
        }
    }

    private fun drawBar(screen: RibaScreen) {
        val root = barBox ?: return
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        root.removeAllViews()
        shut = closed() != null
        root.addView(View(screen.activity).apply { setBackgroundColor(p.divider) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(1, kit.dp(0.5f))))
        closed()?.let { why ->
            root.addView(kit.note(why(s)).apply { gravity = Gravity.CENTER; setPadding(kit.dp(16), kit.dp(16), kit.dp(16), kit.dp(16)) })
            return
        }
        replyTo?.let { to ->
            root.addView(LinearLayout(screen.activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(kit.dp(16), kit.dp(6), kit.dp(6), 0)
                addView(kit.text(s.langReplyTo(to.author.name), Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(kit.icon(Glyph.close(p.textSecondary)).apply {
                    setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8))
                    contentDescription = s.cancel
                    setOnClickListener {
                        replyTo = null
                        drawBar(screen)
                    }
                }, LinearLayout.LayoutParams(kit.dp(32), kit.dp(32)))
            })
        }
        val send = kit.icon(Glyph.send(p.onAccent)).apply {
            background = kit.rounded(p.accent, 18)
            setPadding(kit.dp(8), kit.dp(8), kit.dp(8), kit.dp(8))
            contentDescription = s.langCommentSend
            visibility = if (text.isBlank()) View.GONE else View.VISIBLE
            alpha = if (sending) 0.45f else 1f
            setOnClickListener { send(screen) }
        }
        val input = kit.field(text, s.langAddComment, 1000, multiLine = true, minLines = 1) {
            text = it
            send.visibility = if (it.isBlank()) View.GONE else View.VISIBLE
        }.apply {
            maxLines = 5
            background = kit.rounded(p.card, 20)
            setPadding(kit.dp(14), kit.dp(9), kit.dp(14), kit.dp(9))
        }
        field = input
        root.addView(LinearLayout(screen.activity).apply {
            gravity = Gravity.BOTTOM
            setPadding(kit.dp(12), kit.dp(8), kit.dp(12), kit.dp(8))
            addView(Avatars.own(kit), LinearLayout.LayoutParams(kit.dp(34), kit.dp(34)).apply { marginEnd = kit.dp(10); bottomMargin = kit.dp(2) })
            addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(send, LinearLayout.LayoutParams(kit.dp(36), kit.dp(36)).apply { marginStart = kit.dp(8); bottomMargin = kit.dp(1) })
        })
    }

    private fun send(screen: RibaScreen) {
        val said = text.trim()
        if (sending || said.isEmpty()) return
        sending = true
        val to = replyTo
        Langs.comment(language.id, said, to?.id) { answer ->
            sending = false
            val sent = answer.value ?: return@comment LangParts.toast(screen, LangParts.why(screen.strings, answer))
            val thread = threads?.firstOrNull { it.top.id == sent.parent }
            if (sent.parent == null) threads = listOf(Thread(sent)) + threads.orEmpty()
            else if (thread != null) {
                thread.top.replies++
                // Into an open thread at once; a folded one opens whole, with it.
                if (thread.open) thread.replies += sent else replies(screen, thread)
            }
            language.comments++
            text = ""
            replyTo = null
            field?.let { keyboard(screen).hideSoftInputFromWindow(it.windowToken, 0) }
            drawBar(screen)
            counted()
            draw(screen)
        }
    }
}
