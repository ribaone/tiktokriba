package app.riba.ui.page

import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.Space
import app.riba.Riba
import app.riba.core.Prefs
import app.riba.feature.lang.Lang
import app.riba.feature.lang.LangEngine
import app.riba.feature.lang.Langs
import app.riba.feature.lang.NxTexts
import app.riba.feature.server.RibaAccount
import app.riba.ui.Avatars
import app.riba.ui.Glyph
import app.riba.ui.InputSheet
import app.riba.ui.LangCover
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/** Languages: the one installed, everyone's catalog as a wall of covers, and one's own with the drafts. */
class LanguagesPage : Page() {
    override fun title(strings: Strings) = strings.langs

    private var mine = false
    private var filter = Langs.Filter()
    private var bases: List<String> = emptyList()
    private var opened = false

    /** The catalog as loaded so far; null before the first answer. */
    private var items: List<Langs.Remote>? = null
    private var next: String? = null
    private var failure: String? = null
    private var asked = 0
    /** What [items] answer: the search also changes on the other tab. */
    private var loaded: Langs.Filter? = null

    private var drafts: List<Lang>? = null
    private var published: List<Langs.Remote> = emptyList()

    /** Under the search field, drawn anew as answers come: the field keeps its focus. */
    private var results: LinearLayout? = null
    private val main = Handler(Looper.getMainLooper())
    private var later: Runnable? = null

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val s = screen.strings
        val root = kit.vertical()
        val list = kit.vertical()
        results = list
        if (!opened) {
            opened = true
            Langs.loadRules { draw(screen) }
            checkUpdate(screen)
        }

        LangEngine.active?.let { root.addView(installed(screen, it), kit.fullWidth(top = kit.dp(12))) }
        update(screen, root)
        LangParts.restart(screen, root)
        root.addView(kit.tabs(listOf(false to s.langCatalog, true to s.langMine), mine) {
            mine = it
            screen.refresh()
        })
        root.addView(search(screen), kit.fullWidth(top = kit.dp(12)))
        root.addView(list)
        if (mine) loadOwn(screen)
        else {
            if (loaded != filter) {
                items = null
                next = null
                failure = null
                load(screen, null)
            }
            if (bases.isEmpty()) Langs.bases { answer ->
                bases = answer.value ?: return@bases
                draw(screen)
            }
        }
        draw(screen)
        return root
    }

    private fun checkUpdate(screen: RibaScreen) {
        val remote = LangEngine.active?.takeIf { it.draft == null }?.remote ?: return
        Langs.versions(remote) { answer ->
            val latest = answer.value?.firstOrNull() ?: return@versions
            val known = Langs.newest?.takeIf { it.first == remote }?.second?.version
            Langs.newest = remote to latest
            if (latest.version != known && latest.version > (LangEngine.active?.version ?: 0) && screen.isTop(this)) screen.refresh()
        }
    }

    /** Under the installed language: its newer version, and whether such ones install themselves. */
    private fun update(screen: RibaScreen, root: LinearLayout) {
        val active = LangEngine.active?.takeIf { it.draft == null } ?: return
        val remote = active.remote ?: return
        val kit = screen.kit
        val s = screen.strings
        val rows = mutableListOf<View>()
        Langs.newest?.takeIf { it.first == remote && it.second.version > active.version }?.second?.let { latest ->
            rows += kit.row(s.langUpdateTo(latest.version), latest.note.ifEmpty { s.langWhatChanged }, Glyph.download(screen.palette.text)) {
                Langs.open(remote) { answer ->
                    answer.value?.let { screen.push(LanguagePage(it)) } ?: LangParts.toast(screen, LangParts.why(s, answer))
                }
            }
        }
        rows += kit.toggle(s.langAutoUpdate, s.langAutoUpdateHint, Glyph.restart(screen.palette.text), Prefs.langAutoUpdate) { Prefs.langAutoUpdate = it }
        root.addView(kit.group(null, *rows.toTypedArray()))
    }

    private fun search(screen: RibaScreen) = FrameLayout(screen.activity).apply {
        val kit = screen.kit
        val s = screen.strings
        addView(kit.field(filter.query, s.langSearch, 64) { typed ->
            filter = filter.copy(query = typed)
            later?.let(main::removeCallbacks)
            later = Runnable { if (mine) draw(screen) else reload(screen) }.also { main.postDelayed(it, if (mine) 0 else 350) }
        }.apply {
            background = kit.rounded(screen.palette.card, 22)
            setPadding(kit.dp(44), 0, kit.dp(16), 0)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, kit.dp(44)))
        addView(kit.icon(Glyph.search(screen.palette.textSecondary)), FrameLayout.LayoutParams(kit.dp(20), kit.dp(20), Gravity.CENTER_VERTICAL).apply { marginStart = kit.dp(14) })
    }

    private fun draw(screen: RibaScreen) {
        val root = results ?: return
        root.removeAllViews()
        if (mine) own(screen, root) else catalog(screen, root)
    }

    /** The installed language, on its colour. */
    private fun installed(screen: RibaScreen, active: LangEngine.Active) = screen.kit.run {
        val s = screen.strings
        val colour = LangCover.of(active.cover)
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = LangCover.paper(active.cover, dp(20))
            setPadding(dp(16), dp(12), dp(12), dp(12))
            addView(vertical(
                text(s.langNow, Tux.Font.SMALL, colour.ink).apply { alpha = 0.75f },
                text(if (active.draft == null && active.remote != null) "${active.name} v${active.version}" else active.name, Tux.Font.BODY_SEMIBOLD, colour.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, dp(2), 0, 0) },
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(text(s.langRemove, Tux.Font.CAPTION_SEMIBOLD, colour.ink).apply {
                gravity = Gravity.CENTER
                background = ripple(rounded(Palette.withAlpha(colour.ink, 0x2E), 17), rounded(0xFFFFFFFF.toInt(), 17))
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    LangEngine.remove(Riba.env)
                    screen.refresh()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = dp(12) })
        }
    }

    private fun catalog(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val s = screen.strings
        root.addView(filters(screen))
        val list = items
        if (list == null && failure == null) root.addView(message(screen, s.langLoading))
        if (list != null) {
            val all = filter.copy(sort = "popular") == Langs.Filter()
            if (list.isEmpty()) root.addView(message(screen, if (all) s.langEmpty else s.langNoneFound))
            // The first one across the whole width, the rest in twos.
            val first = if (filter.query.isBlank()) 1 else 0
            list.take(first).forEach { root.addView(cover(screen, it, wide = true), kit.fullWidth(top = kit.dp(12))) }
            for (two in list.drop(first).chunked(2)) root.addView(LinearLayout(screen.activity).apply {
                for (i in 0..1) addView(two.getOrNull(i)?.let { cover(screen, it, wide = false) } ?: Space(screen.activity),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i == 1) marginStart = kit.dp(10) })
            }, kit.fullWidth(top = kit.dp(10)))
            if (next != null) root.addView(kit.button(s.langMore, primary = false) { load(screen, next) }, kit.fullWidth(top = kit.dp(12)))
        }
        failure?.let {
            root.addView(message(screen, it))
            root.addView(kit.button(s.langRetry, primary = false) { if (items == null) reload(screen) else load(screen, next) }, kit.fullWidth())
        }
    }

    private fun filters(screen: RibaScreen) = HorizontalScrollView(screen.activity).apply {
        val kit = screen.kit
        val s = screen.strings
        isHorizontalScrollBarEnabled = false
        clipToPadding = false
        setPadding(kit.dp(16), kit.dp(10), kit.dp(16), 0)
        fun set(now: Langs.Filter) {
            filter = now
            reload(screen)
        }
        addView(LinearLayout(screen.activity).apply {
            fun add(chip: View) = addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, kit.dp(34)).apply { marginEnd = kit.dp(8) })
            val sorts = listOf("popular" to s.langPopular, "likes" to s.langMostLiked, "new" to s.langNew)
            add(kit.chip(sorts.first { it.first == filter.sort }.second, on = filter.sort != "popular", opens = true) {
                LangParts.choose(screen, s.langSort, sorts, filter.sort) { set(filter.copy(sort = it)) }
            })
            add(kit.chip(filter.base?.let { NxTexts.name(it, s.locale) } ?: s.langAnyBase, on = filter.base != null, opens = true) {
                val known = (bases + listOfNotNull(filter.base)).distinct().map { it to NxTexts.name(it, s.locale) }
                LangParts.choose(screen, s.langBase, listOf(null to s.langAnyBase) + known, filter.base) { set(filter.copy(base = it)) }
            })
            add(kit.chip(s.langLikedByMe, on = filter.liked) { set(filter.copy(liked = !filter.liked)) })
        })
    }

    private fun reload(screen: RibaScreen) {
        items = null
        next = null
        failure = null
        load(screen, null)
        draw(screen)
    }

    private fun load(screen: RibaScreen, cursor: String?) {
        val ask = ++asked
        loaded = filter
        Langs.list(filter, cursor) { answer ->
            // Only the latest question counts: the search or the filters may have changed since.
            if (ask != asked) return@list
            val page = answer.value
            failure = if (page == null) LangParts.why(screen.strings, answer) else null
            if (page != null) {
                items = (if (cursor == null) emptyList() else items.orEmpty()) + page.items
                next = page.next
            }
            if (screen.isTop(this) && !mine) draw(screen)
        }
    }

    /** A language as its cover: the change, then whose it is. */
    private fun cover(screen: RibaScreen, language: Langs.Remote, wide: Boolean) = screen.kit.run {
        val colour = LangCover.of(language.cover)
        val pad = dp(if (wide) 18 else 14)
        vertical().apply {
            background = ripple(LangCover.paper(language.cover, dp(20)), LangCover.paper(0, dp(20)))
            setPadding(pad, pad, pad, dp(14))
            setOnClickListener { screen.push(LanguagePage(language)) }
            // Not the main change on every one: nearly everyone rewrites "Follow".
            val samples = language.samples.let { if (it.isEmpty()) it else listOf(it[Math.floorMod(language.id.hashCode(), it.size)]) }
            addView(LangCover(context, language.cover, samples, language.name),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (wide) 104 else 84)).apply { bottomMargin = dp(6) })
            addView(Space(context), LinearLayout.LayoutParams(1, 0, 1f))
            addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(text(language.name, if (wide) Tux.Font.TITLE else Tux.Font.P1_SEMIBOLD, colour.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(text("v${language.version}", Tux.Font.CAPTION_SEMIBOLD, colour.ink).apply { alpha = 0.75f; setPadding(dp(8), 0, 0, 0) })
            })
            if (wide && language.description.isNotBlank()) addView(text(language.description, Tux.Font.P2, colour.ink).apply {
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(4), 0, 0)
            })
            val by = LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(Avatars.view(this@run, language.author.name, listOfNotNull(language.author.avatar), colour), LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) })
                addView(text(language.author.label, Tux.Font.CAPTION, colour.ink).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
            }
            val stats = LangParts.stats(screen, language, colour.ink)
            if (wide) addView(LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, 0)
                addView(by, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(stats)
            }) else {
                addView(by.apply { setPadding(0, dp(6), 0, 0) })
                addView(stats.apply { setPadding(0, dp(8), 0, 0) })
            }
        }
    }

    private fun loadOwn(screen: RibaScreen) = Langs.drafts { found ->
        drafts = found
        draw(screen)
        if (RibaAccount.token() != null) Langs.list(Langs.Filter(sort = "new", mine = true), null) { answer ->
            published = answer.value?.items ?: return@list
            if (mine) draw(screen)
        }
    }

    /** The drafts on this phone, then one's languages in the catalog that have no draft here. */
    private fun own(screen: RibaScreen, root: LinearLayout) {
        val kit = screen.kit
        val s = screen.strings
        root.addView(kit.button(s.langCreate) {
            InputSheet.show(screen.activity, s.langCreate, s.langNameHint, s.langCreateButton, minLength = 2, InputSheet.Extra(max = 60)) { name ->
                val draft = Langs.create(name.replace(Regex("\\s+"), " "), LangCover.COLOURS.indices.random())
                Langs.save(draft)
                screen.push(LanguageEditorPage(draft))
            }
        }, kit.fullWidth(top = kit.dp(12)))
        val all = drafts ?: return
        val words = filter.query.trim()
        fun fits(vararg texts: String) = texts.any { it.contains(words, ignoreCase = true) }
        val byId = published.associateBy { it.id }
        val rows = all.filter { fits(it.name, it.description) }.map { draft ->
            val state = when {
                draft.remote == null -> s.langDraft
                byId[draft.remote]?.hiddenReason != null -> s.langHidden
                else -> s.langPublished
            }
            ownRow(screen, draft.name, draft.cover, "${s.langTexts(draft.strings.size)} · $state") { screen.push(LanguageEditorPage(draft)) }
        } + published.filter { r -> all.none { it.remote == r.id } && fits(r.name, r.description) }.map { r ->
            ownRow(screen, r.name, r.cover, "${s.langTexts(r.stringCount)} · ${if (r.hiddenReason == null) s.langPublished else s.langHidden}") {
                screen.push(LanguagePage(r))
            }
        }
        if (rows.isEmpty()) root.addView(message(screen, if (words.isEmpty()) s.langNoDrafts else s.langNoneFound))
        for (row in rows) root.addView(row, kit.fullWidth(top = kit.dp(10)))
    }

    private fun ownRow(screen: RibaScreen, name: String, cover: Int, about: String, open: () -> Unit) = screen.kit.run {
        val colour = LangCover.of(cover)
        LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(rounded(palette.card, 14), rounded(0xFFFFFFFF.toInt(), 14))
            setPadding(dp(10), dp(10), dp(12), dp(10))
            setOnClickListener { open() }
            addView(text(name.trim().take(1).uppercase(), Tux.Font.LARGE, colour.ink).apply {
                gravity = Gravity.CENTER
                background = LangCover.paper(cover, dp(12))
            }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginEnd = dp(12) })
            addView(vertical(
                text(name, Tux.Font.BODY_SEMIBOLD).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END },
                text(about, Tux.Font.CAPTION, palette.textSecondary).apply { setPadding(0, dp(3), 0, 0) },
            ), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(icon(Glyph.chevron(palette.textSecondary), 20))
        }
    }

    private fun message(screen: RibaScreen, text: String) = screen.kit.run {
        text(text, Tux.Font.P1, palette.textSecondary).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            setPadding(dp(32), dp(32), dp(32), dp(16))
        }
    }
}
