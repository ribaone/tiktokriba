package app.riba.ui.page

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import app.riba.Riba
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.feature.lang.NxTexts
import app.riba.ui.Avatars
import app.riba.ui.Glyph
import app.riba.ui.LangCover
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/** A language in the catalog: its cover, then what it is, its texts and the comments, each on a tab. */
class LanguagePage(
    private var language: Langs.Remote,
    /** Opens on the comments: all, newest first, or only this account's threads ("me"). */
    comments: String? = null,
) : Page() {
    private enum class Tab { ABOUT, TEXTS, COMMENTS }

    override fun title(strings: Strings) = language.name
    override val scrolls get() = false

    /** The one in the catalog's list: it shows the same counts on the way back. */
    private val listed = language
    private var tab = if (comments != null && Langs.rules.comments) Tab.COMMENTS else Tab.ABOUT
    private var failure: String? = null
    private var asked = false
    private var installing = false
    private var liking = false
    private var shown = STEP
    private var query = ""
    private var scrolled = 0
    private val comments = LangComments(language, if (comments == null) "popular" else "new", comments ?: "all") { views?.run { head(); tabs() } }
    private val main = Handler(Looper.getMainLooper())

    /** What is on screen, drawn anew part by part: fields keep their focus, the list its place. */
    private class Views(val head: () -> Unit, val tabs: () -> Unit, val content: () -> Unit)
    private var views: Views? = null

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val head = kit.vertical()
        val tabs = kit.vertical()
        val content = kit.vertical()
        val bar = kit.vertical()
        @Suppress("DEPRECATION")
        screen.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val scroll = ScrollView(screen.activity).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            addView(kit.vertical(cover(screen), head, tabs, content).apply { setPadding(0, 0, 0, kit.dp(24)) })
            setOnScrollChangeListener { _, _, y, _, _ -> scrolled = y }
        }
        fun drawTabs() {
            val s = screen.strings
            tabs.removeAllViews()
            tabs.addView(kit.tabs(listOfNotNull(
                Tab.ABOUT to s.langAbout, Tab.TEXTS to s.langTextsTab(changes().size),
                if (Langs.rules.comments) Tab.COMMENTS to s.langCommentsTab(language.comments) else null,
            ), tab) {
                tab = it
                views?.tabs?.invoke()
                views?.content?.invoke()
                // The new tab starts at its top, not where the last one was scrolled to.
                scroll.post { scroll.scrollTo(0, minOf(scroll.scrollY, tabs.top)) }
            }, kit.matchParent(top = kit.dp(8)))
        }
        fun drawContent() {
            content.removeAllViews()
            bar.removeAllViews()
            when (tab) {
                Tab.ABOUT -> about(screen, content)
                Tab.TEXTS -> texts(screen, content)
                Tab.COMMENTS -> {
                    content.addView(comments.list(screen))
                    bar.addView(comments.composer(screen))
                }
            }
        }
        views = Views({ head(screen, head) }, ::drawTabs, ::drawContent).apply { this.head(); this.tabs(); this.content() }
        if (!asked) load(screen)
        val y = scrolled
        scroll.post { scroll.scrollTo(0, y) }
        return kit.vertical().apply {
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(bar)
        }
    }

    private fun changes() = language.strings?.values?.distinctBy { it.from to it.to }.orEmpty()

    private fun cover(screen: RibaScreen) = screen.kit.run {
        vertical().apply {
            background = LangCover.paper(language.cover, 0)
            setPadding(dp(16), dp(24), dp(16), dp(20))
            addView(LangCover(context, language.cover, language.samples, language.name, animated = true),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(132)))
        }
    }

    private fun head(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        listed.likes = language.likes
        listed.liked = language.liked
        listed.downloads = language.downloads
        listed.comments = language.comments
        root.removeAllViews()
        root.addView(LinearLayout(screen.activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(kit.dp(16), kit.dp(14), kit.dp(4), kit.dp(14))
            background = kit.ripple()
            setOnClickListener { LangParts.openProfile(screen, language.author.uid) }
            addView(Avatars.view(kit, language.author.name, listOfNotNull(language.author.avatar)), LinearLayout.LayoutParams(kit.dp(40), kit.dp(40)).apply { marginEnd = kit.dp(12) })
            addView(kit.vertical(
                kit.text(language.author.name, Tux.Font.P1_SEMIBOLD).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                kit.text(language.author.label, Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 1; setPadding(0, kit.dp(2), 0, 0) },
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(LangParts.stats(screen, language))
        })
        language.hiddenReason?.let { root.addView(kit.note(s.langHiddenWhy(it)).apply { setTextColor(Palette.PINK) }) }

        val active = LangEngine.active?.takeIf { it.remote == language.id }
        val button = when {
            installing -> kit.button(s.langInstalling, primary = false) {}
            active != null && active.version == language.version -> kit.button(s.langRemove, primary = false) {
                LangEngine.remove(Riba.env)
                views?.head?.invoke()
            }
            else -> kit.button(if (active != null) s.langUpdateTo(language.version) else s.langInstall) { install(screen) }
        }
        if (language.strings == null) button.alpha = 0.45f
        root.addView(LinearLayout(screen.activity).apply {
            addView(button, LinearLayout.LayoutParams(0, kit.dp(44), 1f))
            addView(kit.icon(Glyph.heart(if (language.liked) Palette.PINK else p.text, fill = language.liked)).apply {
                background = kit.ripple(kit.rounded(p.card, 8), kit.rounded(0xFFFFFFFF.toInt(), 8))
                setPadding(kit.dp(10), kit.dp(10), kit.dp(10), kit.dp(10))
                contentDescription = "Like"
                setOnClickListener { like(screen) }
            }, LinearLayout.LayoutParams(kit.dp(44), kit.dp(44)).apply { marginStart = kit.dp(8) })
        }, kit.fullWidth())
        LangParts.restart(screen, root)
    }

    /** Says that the texts are still coming, or why they did not; true when they are here. */
    private fun ready(screen: RibaScreen, root: LinearLayout): Boolean {
        if (language.strings != null) return true
        val kit = screen.kit
        root.addView(kit.note(failure ?: screen.strings.langLoading).apply { gravity = Gravity.CENTER; setPadding(kit.dp(32), kit.dp(32), kit.dp(32), kit.dp(16)) })
        if (failure != null) root.addView(kit.button(screen.strings.langRetry, primary = false) { load(screen) }, kit.fullWidth(top = kit.dp(8)))
        return false
    }

    private fun about(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        if (language.description.isNotBlank()) root.addView(kit.text(language.description, Tux.Font.BODY).apply {
            setLineSpacing(0f, 1.2f)
            setPadding(kit.dp(16), kit.dp(16), kit.dp(16), 0)
        })
        if (ready(screen, root)) root.addView(LangParts.preview(screen, language.base, language.strings!!))
        val rows = mutableListOf<View>(kit.row(s.langBase, icon = Glyph.globe(p.text), value = NxTexts.name(language.base, s.locale), end = null))
        rows += kit.row(s.langVersions, icon = Glyph.clock(p.text), value = "v${language.version}") { screen.push(LangVersionsPage(language) { asked = false }) }
        LangEngine.active?.takeIf { it.remote == language.id && it.version < language.version }?.let { old ->
            rows += kit.row(s.langWhatChanged, s.langChangedSince(old.version), Glyph.document(p.text)) { whatChanged(screen, old.version) }
        }
        if (language.mine) {
            rows += kit.row(s.langEdit, icon = Glyph.text(p.text)) { edit(screen) }
            if (Langs.rules.comments) rows += kit.row(s.langCommentSettings, if (Langs.rules.commentWords) s.langCommentSettingsHint else null, Glyph.bubble(p.text)) { if (language.strings != null) screen.push(LangCommentSettingsPage(language)) }
            rows += kit.row(s.langWithdraw, icon = Glyph.trash(p.text), end = null) { withdraw(screen) }
        }
        root.addView(kit.group(null, *rows.toTypedArray(),
            note = if (language.base.substringBefore('-') == s.locale.language) null else s.langOtherBase(NxTexts.name(language.base, s.locale))))
    }

    private fun whatChanged(screen: RibaScreen, since: Int) = Langs.versions(language.id) { answer ->
        val latest = answer.value?.firstOrNull() ?: return@versions LangParts.toast(screen, LangParts.why(screen.strings, answer))
        screen.push(LangVersionPage(language, latest, since, latest.version) { asked = false })
    }

    /** A text changed the same way in many places is one line here. */
    private fun texts(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val s = screen.strings
        if (!ready(screen, root)) return
        val list = kit.vertical()
        fun draw() {
            val words = query.trim()
            val found = changes().filter { it.from.contains(words, ignoreCase = true) || it.to.contains(words, ignoreCase = true) }
            list.removeAllViews()
            if (found.isEmpty()) list.addView(kit.note(s.langNoneFound).apply { gravity = Gravity.CENTER; setPadding(0, kit.dp(32), 0, 0) })
            found.take(shown).forEachIndexed { i, change ->
                if (i > 0) list.addView(kit.divider().apply { (layoutParams as LinearLayout.LayoutParams).marginStart = kit.dp(16) })
                list.addView(LangParts.change(screen, change))
            }
            if (found.size > shown) list.addView(kit.button(s.langMore, primary = false) {
                shown += STEP * 2
                draw()
            }, kit.fullWidth(top = kit.dp(8)))
        }
        val later = Runnable { draw() }
        root.addView(kit.field(query, s.langFindText, 100) {
            query = it
            shown = STEP
            main.removeCallbacks(later)
            main.postDelayed(later, 150)
        }.apply { background = kit.rounded(screen.palette.card, 22) }, kit.fullWidth(top = kit.dp(12)))
        root.addView(list)
        draw()
    }

    private fun load(screen: RibaScreen) {
        asked = true
        failure = null
        Langs.loadRules {
            if (!Langs.rules.comments && tab == Tab.COMMENTS) tab = Tab.ABOUT
            comments.ruled(screen)
            views?.run { head(); tabs(); if (tab == Tab.ABOUT) content() }
        }
        Langs.open(language.id) { answer ->
            answer.value?.let {
                language = it
                comments.language = it
            }
            failure = if (answer.value == null) LangParts.why(screen.strings, answer) else null
            views?.run { head(); tabs(); if (tab != Tab.COMMENTS) content() }
        }
    }

    private fun install(screen: RibaScreen) {
        val strings = language.strings ?: return
        installing = true
        views?.head?.invoke()
        LangParts.install(screen, language.name, language.base, strings, language.id, language.version, null, language.cover) { ok ->
            installing = false
            if (ok) Langs.installed(language.id) { answer ->
                answer.value?.let { language.downloads = it }
                views?.head?.invoke()
            }
            views?.head?.invoke()
        }
    }

    private fun like(screen: RibaScreen) {
        if (liking) return
        liking = true
        val now = !language.liked
        Langs.like(language.id, now) { answer ->
            liking = false
            val likes = answer.value
            if (likes == null) LangParts.toast(screen, LangParts.why(screen.strings, answer))
            else {
                language.liked = now
                language.likes = likes
            }
            views?.head?.invoke()
        }
    }

    /** One's own language: its draft on this phone, or a new one made from the catalog. */
    private fun edit(screen: RibaScreen) = Langs.drafts { drafts ->
        val draft = drafts.firstOrNull { it.remote == language.id }
            ?: if (language.strings == null) return@drafts else Langs.draftOf(language).also(Langs::save)
        screen.push(LanguageEditorPage(draft))
    }

    private fun withdraw(screen: RibaScreen) {
        val s = screen.strings
        Sheet.show(screen.activity, s.langWithdraw, emptyList(), s.langWithdrawText, listOf(
            Sheet.Button(s.langWithdraw, primary = true) {
                LanguageEditorPage.withdraw(screen, language.id) { screen.close(this) }
            },
            Sheet.Button(s.cancel),
        ))
    }

    private companion object {
        const val STEP = 50
    }
}

/** The author's say over the comments under their language. */
class LangCommentSettingsPage(private val language: Langs.Remote) : Page() {
    override fun title(strings: Strings) = strings.langCommentSettings

    private var off = language.commentsOff
    private var words = language.commentWords.joinToString("\n")
    private var busy = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        return kit.vertical().apply {
            addView(kit.group(null, kit.toggle(s.langCommentsOff, s.langCommentsOffHint, Glyph.bubble(screen.palette.text), off) { off = it }))
            if (Langs.rules.commentWords) {
                addView(LangParts.caption(screen, s.langBannedWords))
                addView(kit.field(words, s.langBannedWordsHint, 5200, multiLine = true) { words = it }, kit.fullWidth())
                addView(kit.note(s.langBannedWordsNote))
            }
            addView(kit.button(s.saveTitle) { save(screen) }, kit.fullWidth(top = kit.dp(12)))
        }
    }

    private fun save(screen: RibaScreen) {
        if (busy) return
        busy = true
        val list = words.split(',', '\n').map { it.trim().take(50).trim() }.filter { it.isNotEmpty() }.distinct().take(100)
        val closed = off
        Langs.commentSettings(language.id, closed, list) { answer ->
            busy = false
            if (answer.failure != null) return@commentSettings LangParts.toast(screen, LangParts.why(screen.strings, answer))
            language.commentsOff = closed
            language.commentWords = list
            LangParts.toast(screen, screen.strings.langSaved)
            screen.close(this)
        }
    }
}
