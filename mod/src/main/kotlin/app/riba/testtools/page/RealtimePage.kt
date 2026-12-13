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
import app.riba.testtools.Bodies
import app.riba.testtools.Query
import app.riba.testtools.Realtime
import app.riba.testtools.TestPrefs
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Realtime packets (Frontier channel, websockets), newest first, live. */
class RealtimePage(private var search: String = "") : Page() {
    private enum class Filter(val label: String, val test: (Realtime.Packet) -> Boolean) {
        ALL("Все", { true }),
        IN("↓ Входящие", { it.dir == Realtime.Dir.IN }),
        OUT("↑ Исходящие", { it.dir == Realtime.Dir.OUT }),
        EVENTS("Соединения", { it.dir == Realtime.Dir.EVENT }),
        MINE("Мои", { it.mine }),
    }

    private var filter = Filter.ALL
    private var unlisten: (() -> Unit)? = null
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    override fun title(strings: Strings) = "Реалтайм"

    /** Acks, heartbeats and empty packets. */
    private fun quiet(k: Realtime.Packet) = k.dir != Realtime.Dir.EVENT &&
        (k.payload?.isEmpty() != false || k.headers.any { it.first == "is_ack" && it.second == "1" } || k.decoded?.summary?.contains("heartbeat", true) == true)

    private fun field(k: Realtime.Packet, name: String): String? = when (name) {
        "service" -> k.service?.toString()
        "method" -> k.method?.toString()
        "conn" -> k.conn
        "type" -> k.type
        "model" -> k.decoded?.model?.name
        "header" -> k.headers.joinToString("\n") { "${it.first}: ${it.second}" }
        "body" -> k.decoded?.tree?.toString() ?: k.plain()?.let(Bodies::textOrNull)
        else -> null
    }
    override val scrolls get() = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()
        val shown = mutableListOf<Realtime.Packet>()
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(position: Int) = shown[position]
            override fun getItemId(position: Int) = shown[position].id.toLong()
            override fun hasStableIds() = true
            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val row = (convertView as? LinearLayout) ?: kit.vertical().apply {
                    setPadding(kit.dp(16), kit.dp(10), kit.dp(16), kit.dp(10))
                    background = kit.ripple()
                    addView(kit.text("", Tux.Font.P2).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END; typeface = Typeface.MONOSPACE })
                    addView(kit.text("", Tux.Font.SMALL, p.textSecondary).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setPadding(0, kit.dp(3), 0, 0) })
                }
                val k = shown[position]
                (row.getChildAt(0) as TextView).apply {
                    text = "${k.dir.arrow} ${k.decoded?.summary ?: k.title}"
                    val quiet = k.dir == Realtime.Dir.EVENT || k.payload?.isEmpty() != false
                    setTextColor(when {
                        quiet -> p.textSecondary
                        k.dir == Realtime.Dir.IN -> 0xFF20B26C.toInt()
                        else -> p.accent
                    })
                }
                (row.getChildAt(1) as TextView).text = buildList {
                    add(time.format(Date(k.time)))
                    add(k.conn)
                    if (k.service != null && k.service != 0) add("${k.service}/${k.method}")
                    k.decoded?.format?.takeIf { it.isNotEmpty() }?.let(::add)
                    k.payload?.takeIf { it.isNotEmpty() }?.let { add(Bodies.size(it.size.toLong())) }
                    if (k.mine) add("мой")
                }.joinToString(" · ")
                return row
            }
        }
        val list = ListView(screen.activity).apply {
            this.adapter = adapter
            divider = null
            setOnItemClickListener { _, _, position, _ -> screen.push(PacketPage(shown[position].id)) }
        }
        val summary = kit.note("")
        fun reload() {
            val q = search.trim()
            shown.clear()
            val query = Query.parse(q)
            val acks = TestPrefs.hideAcks
            shown += Realtime.snapshot().filter { k ->
                filter.test(k) && !(acks && quiet(k)) &&
                    (query.isEmpty || query.matches("${k.decoded?.summary} ${k.decoded?.model?.short} ${k.title} ${k.conn} ${k.headers} ${k.note}") { field(k, it) })
            }
            adapter.notifyDataSetChanged()
            summary.text = buildString {
                append("${shown.size} из ${Realtime.snapshot().size}")
                if (!TestPrefs.capture) append(" · запись на паузе")
                if (!Realtime.installed) append(" · хуки не встали")
                else when (Realtime.connected()) {
                    true -> append(" · сокет подключён")
                    false -> append(" · сокет не подключён")
                    null -> if (!Realtime.ready) append(" · канал ещё не виден")
                }
            }
        }
        root.addView(TestUi.input(kit, search, "send_message -ack svc:5 model:… body:текст") { search = it; reload() }
            .apply { layoutParams = kit.fullWidth(kit.dp(8)) })
        val chips = LinearLayout(screen.activity).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), 0) }
        fun lp() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) }
        fun drawChips() {
            chips.removeAllViews()
            for (f in Filter.entries) chips.addView(kit.chip(f.label, f == filter) { filter = f; drawChips(); reload() }, lp())
            chips.addView(kit.chip("Без ack", TestPrefs.hideAcks) { TestPrefs.hideAcks = !TestPrefs.hideAcks; drawChips(); reload() }, lp())
            chips.addView(kit.chip("＋ Пакет", false) { screen.push(PacketBuilderPage(Realtime.Draft())) }, lp())
            chips.addView(kit.chip("Очистить", false) { Realtime.clear() }, lp())
        }
        drawChips()
        root.addView(HorizontalScrollView(screen.activity).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
        root.addView(summary)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        reload()
        unlisten?.invoke()
        unlisten = Realtime.listen {
            if (!screen.isShowing) unlisten?.invoke()
            else if (screen.isTop(this)) reload()
        }
        return root
    }
}
