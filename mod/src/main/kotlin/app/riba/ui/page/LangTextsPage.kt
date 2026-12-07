package app.riba.ui.page

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.riba.Riba
import app.riba.feature.lang.Change
import app.riba.feature.lang.Inserts
import app.riba.feature.lang.Lang
import app.riba.feature.lang.Langs
import app.riba.feature.lang.NxTexts
import app.riba.ui.InputSheet
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Sheet
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Every text of TikTok in the draft's base language, with search by word or
 * id. TikTok has many copies of a text under different ids ("Friends" is in
 * 60 places), so equal texts are one line and change together; [only] lists
 * the places of one text separately.
 */
class LangTextsPage(private val draft: Lang, private val only: List<String>? = null) : Page() {
    override fun title(strings: Strings) = strings.langEditTexts
    override val scrolls get() = false

    /** Equal texts: the base text and the keys it is under. */
    private class Group(val text: String, val keys: List<String>)

    private var groups: List<Group>? = null
    private var shown: List<Group> = emptyList()
    private var query = ""
    private var asked = 0
    private val main = Handler(Looper.getMainLooper())

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val s = screen.strings
        val count = kit.note(s.langLoading)

        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()

            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = convertView as? LinearLayout ?: kit.vertical(
                    kit.text("", Tux.Font.P1).apply { maxLines = 3; ellipsize = TextUtils.TruncateAt.END },
                    kit.text("", Tux.Font.CAPTION, p.textSecondary).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, kit.dp(3), 0, 0) },
                ).apply {
                    setPadding(kit.dp(16), kit.dp(11), kit.dp(16), kit.dp(11))
                    layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                }
                val group = shown[position]
                val change = group.keys.firstNotNullOfOrNull { draft.strings[it] }
                (row.getChildAt(0) as TextView).apply {
                    text = change?.to ?: group.text
                    setTextColor(if (change == null) p.text else p.accent)
                }
                val where = if (group.keys.size > 1) s.langPlaces(group.keys.size) else group.keys[0].substringAfter(':')
                (row.getChildAt(1) as TextView).text = if (change == null) where else "${s.langWas(group.text)} · $where"
                return row
            }
        }
        val list = ListView(screen.activity).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            isFastScrollEnabled = true
            clipToPadding = false
            setPadding(0, 0, 0, kit.dp(24))
            this.adapter = adapter
            setOnItemClickListener { _, _, position, _ -> shown.getOrNull(position)?.let { edit(screen, it) { adapter.notifyDataSetChanged() } } }
        }

        fun search() {
            val all = groups ?: return
            val ask = ++asked
            val words = query.trim()
            val changed = draft.strings.mapValues { it.value.to }
            Langs.background({ find(all, words, changed) }) { found ->
                if (ask != asked || found == null) return@background
                shown = found
                count.text = if (words.isEmpty()) s.langTextsHelp else s.langFound(found.size)
                adapter.notifyDataSetChanged()
            }
        }
        val later = Runnable { search() }

        val before = draft.strings.toMap()
        val updated = draft.tiktokVersion != Riba.env.target.tiktokVersion
        var moved: Map<String, Change>? = null
        Langs.background({
            groups ?: run {
                val texts = NxTexts.load(Riba.env.base.assets, draft.base)
                if (updated) moved = texts?.let { Lang.resolve(before, it) }
                if (only != null) only.mapNotNull { key -> texts?.text(key)?.let { Group(it, listOf(key)) } }
                else texts?.all.orEmpty().groupBy { Lang.kind(it.first) + it.second }.values.map { same -> Group(same[0].second, same.map { it.first }) }
            }
        }) {
            // Begun on another TikTok version: from here on under this one's ids.
            moved?.let { now ->
                draft.strings.clear()
                draft.strings.putAll(now)
                draft.tiktokVersion = Riba.env.target.tiktokVersion
                Langs.save(draft)
            }
            groups = it.orEmpty()
            search()
        }

        return kit.vertical().apply {
            if (only == null) addView(kit.field(query, s.langTextSearch, 200) {
                query = it
                main.removeCallbacks(later)
                main.postDelayed(later, 200)
            }, kit.fullWidth(top = kit.dp(12)))
            addView(count)
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    /** Changed ones first; a query is an id ("7f114c77", "0x7f114c77", or in decimal) or part of the old or the new text. */
    private fun find(all: List<Group>, words: String, changed: Map<String, String>): List<Group> {
        val id = words.lowercase().removePrefix("0x").takeIf { Regex("7f1[01][0-9a-f]{4}").matches(it) }
            ?: words.toIntOrNull()?.let(NxTexts::hex)?.takeIf { it.startsWith("7f1") }
        if (id != null) {
            // Just that place, not its equals elsewhere.
            return all.flatMap { g -> g.keys.filter { it.split(':')[1] == id }.map { Group(g.text, listOf(it)) } }
        }
        val found = if (words.isEmpty()) all else all.filter { g ->
            g.text.contains(words, ignoreCase = true) || g.keys.any { changed[it]?.contains(words, ignoreCase = true) == true }
        }
        val (first, rest) = found.partition { g -> g.keys.any { it in changed } }
        // Among the found, the shortest are the likeliest: "Like" before a paragraph about likes.
        return first + if (words.isEmpty()) rest else rest.sortedBy { it.text.length }
    }

    private fun edit(screen: RibaScreen, group: Group, changed: () -> Unit) {
        val s = screen.strings
        val inserts = Inserts.of(group.text).joinToString("  ")
        val now = group.keys.firstNotNullOfOrNull { draft.strings[it] }
        fun set(text: String?) {
            for (key in group.keys) if (text == null || text == group.text) draft.strings.remove(key) else draft.strings[key] = Change(group.text, text)
            Langs.save(draft)
            changed()
        }
        val buttons = buildList {
            if (now != null) add(Sheet.Button(s.langRevert) { set(null) })
            if (group.keys.size > 1) add(Sheet.Button(s.langOneByOne) { screen.push(LangTextsPage(draft, group.keys)) })
        }
        val where = if (group.keys.size > 1) s.langPlaces(group.keys.size) else group.keys[0].substringAfter(':')
        InputSheet.show(
            screen.activity, where, group.text, s.saveTitle,
            extra = InputSheet.Extra(
                value = now?.to ?: group.text,
                note = group.text + if (inserts.isEmpty()) "" else "\n\n${s.langInserts(inserts)}",
                exact = true, max = 5000, buttons = buttons,
                refuse = { text -> if (Inserts.fit(group.text, text)) null else if (inserts.isEmpty()) s.langInsertsExtra else s.langInsertsWrong(inserts) },
            ),
        ) { set(it) }
    }
}
