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
import app.riba.testtools.Routes
import app.riba.ui.Page
import app.riba.ui.Palette
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux

/**
 * Every address TikTok's internal router knows, searchable, narrowed by
 * kind; a tap opens the address's page, from where it is opened.
 */
class RoutesPage(private var search: String = "") : Page() {
    private enum class Filter(val label: String) { ALL("Все"), DEBUG("Отладка"), ACTIVITY("Экраны"), FRAGMENT("Фрагменты"), PAGE("Страницы"), ACTION("Действия") }

    private var filter = Filter.ALL

    override fun title(strings: Strings) = "Роутер TikTok"
    override val scrolls get() = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        val all = Routes.all()
        Routes.problem?.let { return kit.vertical(kit.note(it)) }

        val shown = mutableListOf<Routes.Route>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = position.toLong()
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? LinearLayout) ?: kit.vertical().apply {
                    setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(10))
                    background = kit.ripple()
                    addView(kit.text("", Tux.Font.P2).apply { typeface = Typeface.MONOSPACE; maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                    addView(kit.text("", Tux.Font.SMALL, p.textSecondary).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setPadding(0, kit.dp(3), 0, 0) })
                }
                val r = shown[position]
                (row.getChildAt(0) as TextView).apply {
                    text = r.url
                    setTextColor(if (r.risky) Palette.PINK else p.text)
                }
                (row.getChildAt(1) as TextView).text = buildList {
                    add("${r.shortTarget} · ${r.kind.label}")
                    if (r.external) add("внешний")
                    if (r.interceptors.isNotEmpty()) add("перехватчики: ${r.interceptors.size}")
                    if (r.risky) add("осторожно")
                }.joinToString(" · ")
                return row
            }
        }

        val summary = kit.note("")
        fun reload() {
            val q = search.trim()
            shown.clear()
            shown += all.filter { r ->
                when (filter) {
                    Filter.ALL -> true
                    Filter.DEBUG -> r.debug
                    Filter.ACTIVITY -> r.kind == Routes.Kind.ACTIVITY
                    Filter.FRAGMENT -> r.kind == Routes.Kind.FRAGMENT
                    Filter.PAGE -> r.kind == Routes.Kind.PAGE
                    Filter.ACTION -> r.kind == Routes.Kind.ACTION || r.kind == Routes.Kind.OTHER
                } && (q.isEmpty() || r.url.contains(q, true) || r.target.contains(q, true))
            }
            adapter.notifyDataSetChanged()
            summary.text = "${shown.size} из ${all.size}. Красные — осторожно (аккаунт, оплата, сообщения)."
        }

        root.addView(TestUi.input(kit, search, "Адрес или класс") {
            search = it
            reload()
        }.apply { layoutParams = kit.fullWidth(kit.dp(8)) })

        val chips = LinearLayout(screen.activity).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), 0) }
        fun drawChips() {
            chips.removeAllViews()
            for (f in Filter.entries) chips.addView(kit.chip(f.label, filter == f) { filter = f; drawChips(); reload() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) })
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
            setOnItemClickListener { _, _, position, _ -> screen.push(RoutePage(shown[position])) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        reload()
        return root
    }
}
