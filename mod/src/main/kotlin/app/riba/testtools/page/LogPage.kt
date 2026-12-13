package app.riba.testtools.page

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import app.riba.testtools.Bodies
import app.riba.testtools.NetEntry
import app.riba.testtools.NetLog
import app.riba.testtools.Query
import app.riba.testtools.TestPrefs
import app.riba.ui.Page
import app.riba.ui.RibaScreen
import app.riba.ui.Strings
import app.riba.ui.Tux
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The request monitor: every request TikTok made, newest first, live. */
class LogPage(private var search: String = "") : Page() {
    private companion object {
        /** TikTok's logs, analytics and monitoring: most of the traffic, rarely what is looked for. */
        val NOISE = Regex(
            "^(log|mon|xlog|sdk-log|abtest|applog)[\\w.-]*\\.|applog|/monitor|/app_log|/collect|/log_settings|/slardar|/apm|" +
                "/service/2/(device_register|app_alert|log)",
        )

        /** A row's field for a [Query] (the body only when asked). */
        fun field(e: NetEntry, name: String, query: Query): String? = when (name) {
            "host" -> e.host
            "method" -> e.method
            "status" -> if (e.error != null) "err" else e.status.toString()
            "path" -> e.path
            "url" -> e.url
            "header" -> (e.wire?.headers.orEmpty() + e.response?.headers.orEmpty()).joinToString("\n") { "${it.first}: ${it.second}" }
            "body" -> if (query.asks("body")) listOfNotNull(e.wire?.body, e.response?.body).joinToString("\n") { Bodies.textOrNull(it).orEmpty() } else null
            else -> null
        }
    }

    private enum class Filter(val label: String, val test: (NetEntry) -> Boolean) {
        ALL("Все", { true }),
        API("API", { !it.cronetOnly && it.response?.mime?.let { m -> m.contains("json") || m.contains("protobuf") || m.contains("octet") } != false }),
        ERRORS("Ошибки", { it.error != null || it.status >= 400 }),
        SIGNED("С подписью", { !it.signature.isNullOrEmpty() }),
        OURS("Мои", { it.ours }),
    }

    private var filter = Filter.ALL
    private var unlisten: (() -> Unit)? = null
    private val time = SimpleDateFormat("HH:mm:ss", Locale.US)

    override fun title(strings: Strings) = "Монитор запросов"
    override val scrolls get() = false

    override fun build(screen: RibaScreen): View {
        val kit = screen.kit
        val p = screen.palette
        val root = kit.vertical()

        val shown = mutableListOf<NetEntry>()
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
                val e = shown[position]
                val first = SpannableStringBuilder()
                first.append(e.method.padEnd(4)).setSpan(StyleSpan(Typeface.BOLD), 0, first.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                first.append(' ')
                val s = first.length
                first.append(when {
                    e.error != null -> "ERR"
                    e.status > 0 -> e.status.toString()
                    e.cronetOnly -> "sig"
                    else -> "…"
                })
                first.setSpan(ForegroundColorSpan(TestUi.statusColor(kit, e.status, e.error != null)), s, first.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                first.append(' ').append(e.path.ifEmpty { e.url })
                (row.getChildAt(0) as TextView).text = first
                (row.getChildAt(1) as TextView).text = buildList {
                    add(e.host)
                    add(time.format(Date(e.at)))
                    if (e.millis >= 0) add("${e.millis} мс")
                    e.response?.body?.let { add(Bodies.size(it.size.toLong())) }
                    if (!e.signature.isNullOrEmpty()) add("подписан")
                    if (e.ours) add("мой")
                    if (e.cronetOnly) add("только Cronet")
                }.joinToString(" · ")
                return row
            }
        }

        val list = ListView(screen.activity).apply {
            this.adapter = adapter
            divider = null
            isVerticalScrollBarEnabled = true
            setOnItemClickListener { _, _, position, _ -> screen.push(EntryPage(shown[position].id)) }
        }

        val summary = kit.note("")
        fun reload() {
            val q = search.trim()
            shown.clear()
            val query = Query.parse(q)
            val hidden = TestPrefs.hidden
            val noise = TestPrefs.hideNoise
            var cut = 0
            shown += NetLog.snapshot().filter { e ->
                if (!filter.test(e)) return@filter false
                if ((noise && filter != Filter.OURS && !e.ours && NOISE.containsMatchIn(e.host + e.path)) || hidden.any { h -> e.host.contains(h, true) || e.path.contains(h, true) }) {
                    cut++
                    return@filter false
                }
                query.isEmpty || query.matches("${e.method} ${e.url}") { field -> field(e, field, query) }
            }
            adapter.notifyDataSetChanged()
            summary.text = buildString {
                append("${shown.size} из ${NetLog.snapshot().size}")
                if (cut > 0) append(" · скрыто $cut")
                if (!TestPrefs.capture) append(" · запись на паузе")
                if (!NetLog.installed) append(" · хуки не встали, см. дневник")
            }
        }

        root.addView(TestUi.input(kit, search, "feed -log host:api m:post s:4xx body:слово") {
            search = it
            reload()
        }.apply { layoutParams = kit.fullWidth(kit.dp(8)) })

        val chips = LinearLayout(screen.activity).apply { setPadding(kit.dp(16), kit.dp(8), kit.dp(16), 0) }
        fun drawChips() {
            chips.removeAllViews()
            for (f in Filter.entries) chips.addView(kit.chip(f.label, f == filter) {
                filter = f
                drawChips()
                reload()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) })
            chips.addView(kit.chip(if (TestPrefs.capture) "❚❚ Пауза" else "▶ Запись", !TestPrefs.capture) {
                TestPrefs.capture = !TestPrefs.capture
                drawChips()
                reload()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) })
            chips.addView(kit.chip("Без шума", TestPrefs.hideNoise) {
                TestPrefs.hideNoise = !TestPrefs.hideNoise
                drawChips()
                reload()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) })
            if (TestPrefs.hidden.isNotEmpty()) chips.addView(kit.chip("Скрытые: ${TestPrefs.hidden.size}", false, opens = true) {
                TestUi.ask(kit, "Скрытые хосты и пути", listOf("по одному в строке" to TestPrefs.hidden.joinToString("\n"))) { (text) ->
                    TestPrefs.hidden = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    drawChips()
                    reload()
                    null
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = kit.dp(6) })
            chips.addView(kit.chip("Очистить", false) { NetLog.clear() })
        }
        drawChips()
        root.addView(HorizontalScrollView(screen.activity).apply {
            isHorizontalScrollBarEnabled = false
            addView(chips)
        })
        root.addView(summary)
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        reload()
        unlisten?.invoke()
        unlisten = NetLog.listen {
            if (!screen.isShowing) unlisten?.invoke()
            else if (screen.isTop(this)) reload()
        }
        return root
    }
}
