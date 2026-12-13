package app.riba.testtools.page

import android.graphics.Typeface
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.riba.testtools.Apis
import app.riba.testtools.NetLog
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * TikTok's APIs, every retrofit method its code declares: searchable by path,
 * class or parameter name, narrowed by the first part of the path; the ones
 * the monitor has seen are marked.
 */
class ApisPage(private var search: String = "") : Page() {
    private var prefix: String? = null
    private var seenOnly = false

    override fun title(strings: Strings) = "API TikTok"
    override val scrolls get() = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        val all = Apis.all()
        Apis.problem?.let { return kit.vertical(kit.note(it)) }

        val seen = NetLog.snapshot().groupingBy { it.path }.eachCount()
        fun timesSeen(api: Apis.Api) = if (api.absolute) 0 else seen.entries.sumOf { (path, n) -> if (api.matches(path)) n else 0 }

        val shown = mutableListOf<Apis.Api>()
        val counts = HashMap<Apis.Api, Int>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? LinearLayout) ?: kit.vertical().apply {
                    setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(10))
                    background = kit.ripple()
                    addView(kit.text("", Tux.Font.P2).apply { typeface = Typeface.MONOSPACE; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                    addView(kit.text("", Tux.Font.SMALL, p.textSecondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, kit.dp(3), 0, 0) })
                }
                val a = shown[position]
                (row.getChildAt(0) as TextView).text = "${a.verb.padEnd(4)} ${a.path.ifEmpty { "(@Url)" }}"
                val n = counts.getOrPut(a) { timesSeen(a) }
                (row.getChildAt(1) as TextView).text = buildList {
                    add("${a.shortOwner}.${a.method}")
                    add("${a.params.count { it.kind != "continuation" }} парам.")
                    a.encoding?.let(::add)
                    if (n > 0) add("● видели $n")
                }.joinToString(" · ")
                return row
            }
        }

        val summary = kit.note("")
        fun reload() {
            val q = search.trim()
            shown.clear()
            shown += all.filter { a ->
                (prefix == null || a.path.trimStart('/').startsWith(prefix!!)) &&
                    (!seenOnly || timesSeen(a) > 0) &&
                    (q.isEmpty() || a.path.contains(q, true) || a.owner.contains(q, true) || a.method.contains(q, true) ||
                        a.params.any { it.name?.contains(q, true) == true } || a.model?.contains(q, true) == true)
            }
            adapter.notifyDataSetChanged()
            summary.text = "${shown.size} из ${all.size} методов · TikTok ${Apis.tiktokVersion ?: "?"}"
        }

        root.addView(TestUi.input(kit, search, "Путь, класс, метод, параметр или модель") {
            search = it
            reload()
        }.apply { layoutParams = kit.fullWidth(kit.dp(8)) })

        // The busiest first path parts: aweme, tiktok, webcast, passport…
        val prefixes = all.mapNotNull { a -> a.path.trimStart('/').substringBefore('/').takeIf { it.isNotEmpty() && !a.absolute } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(12).map { it.key }
        val chips = LinearLayout(screen.activity).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), 0) }
        fun drawChips() {
            chips.removeAllViews()
            val lp = { LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) } }
            chips.addView(kit.chip("● Виденные", seenOnly) { seenOnly = !seenOnly; drawChips(); reload() }, lp())
            chips.addView(kit.chip("Все", prefix == null) { prefix = null; drawChips(); reload() }, lp())
            for (x in prefixes) chips.addView(kit.chip("/$x", prefix == x) { prefix = x; drawChips(); reload() }, lp())
        }
        drawChips()
        root.addView(HorizontalScrollView(screen.activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        root.addView(summary)
        root.addView(ListView(screen.activity).apply {
            this.adapter = adapter
            divider = null
            isFastScrollEnabled = true
            setOnItemClickListener { _, _, position, _ -> screen.push(ApiPage(shown[position])) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        reload()
        return root
    }
}
